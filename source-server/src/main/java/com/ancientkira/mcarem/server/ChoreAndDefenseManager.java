package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class ChoreAndDefenseManager {
    private static final Set<Material> LOG_MATERIALS = Set.of(
            Material.OAK_LOG, Material.BIRCH_LOG, Material.SPRUCE_LOG,
            Material.JUNGLE_LOG, Material.ACACIA_LOG, Material.DARK_OAK_LOG,
            Material.CHERRY_LOG, Material.MANGROVE_LOG
    );
    private static final Set<Material> ORE_MATERIALS = Set.of(
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE
    );

    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;
    private long tickCounter;

    public ChoreAndDefenseManager(MCAremServerPlugin plugin, VillagerProfileManager profiles) {
        this.plugin = plugin;
        this.profiles = profiles;
    }

    public void tick() {
        tickCounter++;
        if (tickCounter % 20 != 0) return;

        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (!(entity instanceof Mob mob) || !profiles.isSupportedSocialEntity(mob)) continue;

                // 1. Equip armor/weapons from shared villager inventory if Wear Armor or Guard/Archer
                if (mob instanceof Villager villager) {
                    syncEquipment(villager);
                }

                // 2. Active Chores (Harvesting, Chopping, Fishing, Hunting, Prospecting)
                String chore = profiles.getChore(mob);
                if (!"NONE".equals(chore)) {
                    tickChore(mob, chore);
                }

                // 3. Guard & Archer combat patrol
                String role = profiles.getCustomRole(mob);
                if ("GUARD".equals(role) || "ARCHER".equals(role) || "MERCENARY".equals(role) || profiles.isGuard(mob)) {
                    tickGuardCombat(mob, "ARCHER".equals(role));
                }

                // 4. Firefighter extinguishes nearby fires and heals burned entities
                if ("FIREFIGHTER".equals(role)) {
                    tickFirefighter(mob);
                }

                // 5. Cleric Aid & Medical Insurance healing
                if (mob instanceof Villager v && v.getProfession() == Villager.Profession.CLERIC) {
                    tickClericAid(v);
                }

                // 6. Family Calm & Rain/Night Escort (every 5 seconds)
                if (tickCounter % 100 == 0) {
                    tickFamilySupport(mob);
                }
            }
        }
    }

    private void syncEquipment(Villager villager) {
        EntityEquipment eq = villager.getEquipment();
        if (eq == null) return;
        boolean wearArmor = profiles.isWearingArmor(villager) || profiles.isGuard(villager)
                || List.of("GUARD", "ARCHER", "MERCENARY").contains(profiles.getCustomRole(villager));
        List<ItemStack> bag = profiles.getSharedInventory(villager);
        if (!wearArmor) return;

        for (ItemStack item : bag) {
            if (item == null || item.getType().isAir()) continue;
            String name = item.getType().name();
            if (name.endsWith("_HELMET") && eq.getHelmet().getType().isAir()) eq.setHelmet(item.clone());
            else if (name.endsWith("_CHESTPLATE") && eq.getChestplate().getType().isAir()) eq.setChestplate(item.clone());
            else if (name.endsWith("_LEGGINGS") && eq.getLeggings().getType().isAir()) eq.setLeggings(item.clone());
            else if (name.endsWith("_BOOTS") && eq.getBoots().getType().isAir()) eq.setBoots(item.clone());
            else if ((name.endsWith("_SWORD") || name.endsWith("_AXE") || item.getType() == Material.BOW || item.getType() == Material.CROSSBOW)
                    && eq.getItemInMainHand().getType().isAir()) {
                eq.setItemInMainHand(item.clone());
            }
        }
    }

    private void tickChore(Mob villager, String chore) {
        if (tickCounter % 60 != 0) return;
        Location origin = villager.getLocation();
        World world = origin.getWorld();

        switch (chore) {
            case "HARVEST" -> {
                for (int dx = -4; dx <= 4; dx++) {
                    for (int dz = -4; dz <= 4; dz++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            Block b = origin.clone().add(dx, dy, dz).getBlock();
                            if (b.getBlockData() instanceof org.bukkit.block.data.Ageable ageable
                                    && ageable.getAge() == ageable.getMaximumAge()) {
                                Material cropType = b.getType();
                                ItemStack reward = switch (cropType) {
                                    case WHEAT -> new ItemStack(Material.WHEAT, 2);
                                    case CARROTS -> new ItemStack(Material.CARROT, 2);
                                    case POTATOES -> new ItemStack(Material.POTATO, 2);
                                    case BEETROOTS -> new ItemStack(Material.BEETROOT, 2);
                                    default -> null;
                                };
                                if (reward != null) {
                                    ageable.setAge(0);
                                    b.setBlockData(ageable);
                                    profiles.addToSharedInventory(villager, reward);
                                    world.playSound(b.getLocation(), Sound.ITEM_CROP_PLANT, 0.7F, 1.0F);
                                    return;
                                }
                            }
                        }
                    }
                }
            }
            case "CHOP" -> {
                for (int dx = -5; dx <= 5; dx++) {
                    for (int dz = -5; dz <= 5; dz++) {
                        for (int dy = 0; dy <= 4; dy++) {
                            Block b = origin.clone().add(dx, dy, dz).getBlock();
                            if (LOG_MATERIALS.contains(b.getType())) {
                                Material log = b.getType();
                                b.setType(Material.AIR);
                                profiles.addToSharedInventory(villager, new ItemStack(log, 1));
                                world.playSound(b.getLocation(), Sound.BLOCK_WOOD_BREAK, 0.8F, 1.0F);
                                return;
                            }
                        }
                    }
                }
            }
            case "FISH" -> {
                boolean nearWater = false;
                for (int dx = -4; dx <= 4 && !nearWater; dx++) {
                    for (int dz = -4; dz <= 4 && !nearWater; dz++) {
                        if (origin.clone().add(dx, -1, dz).getBlock().getType() == Material.WATER
                                || origin.clone().add(dx, 0, dz).getBlock().getType() == Material.WATER) {
                            nearWater = true;
                        }
                    }
                }
                if (nearWater && tickCounter % 120 == 0) {
                    Material fish = (tickCounter / 120) % 2 == 0 ? Material.COD : Material.SALMON;
                    profiles.addToSharedInventory(villager, new ItemStack(fish, 1));
                    world.playSound(origin, Sound.ENTITY_FISHING_BOBBER_SPLASH, 0.6F, 1.2F);
                }
            }
            case "HUNT" -> {
                if (tickCounter % 140 == 0) {
                    Animals target = world.getNearbyEntities(origin, 8, 4, 8).stream()
                            .filter(Animals.class::isInstance)
                            .map(Animals.class::cast)
                            .filter(a -> !(a instanceof org.bukkit.entity.Tameable t && t.isTamed()))
                            .findFirst().orElse(null);
                    if (target != null) {
                        target.damage(4.0, villager);
                        profiles.addToSharedInventory(villager, new ItemStack(Material.COOKED_BEEF, 1));
                    }
                }
            }
            case "PROSPECT" -> {
                if (tickCounter % 100 == 0) {
                    Player assigner = profiles.getChoreAssigner(villager).map(Bukkit::getPlayer).orElse(null);
                    if (assigner == null) return;
                    for (int dx = -8; dx <= 8; dx++) {
                        for (int dy = -8; dy <= 4; dy++) {
                            for (int dz = -8; dz <= 8; dz++) {
                                Block b = origin.clone().add(dx, dy, dz).getBlock();
                                if (ORE_MATERIALS.contains(b.getType())) {
                                    assigner.sendMessage(Component.text(profiles.getFullName(villager)
                                            + " spotted " + b.getType().name() + " at ("
                                            + b.getX() + ", " + b.getY() + ", " + b.getZ() + ")!", NamedTextColor.AQUA));
                                    return;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private void tickGuardCombat(Mob guard, boolean archer) {
        World world = guard.getWorld();
        LivingEntity threat = world.getNearbyEntities(guard.getLocation(), 16, 8, 16).stream()
                .filter(e -> e instanceof Monster || (e instanceof LivingEntity l && profiles.isOutlaw(l) && !e.equals(guard)))
                .map(LivingEntity.class::cast)
                .filter(LivingEntity::isValid)
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(guard.getLocation())))
                .orElse(null);

        if (threat == null) return;
        double distSq = threat.getLocation().distanceSquared(guard.getLocation());
        if (archer && distSq > 9.0 && distSq <= 256.0 && tickCounter % 40 == 0) {
            Arrow arrow = guard.launchProjectile(Arrow.class,
                    threat.getEyeLocation().subtract(guard.getEyeLocation()).toVector().normalize().multiply(1.6));
            arrow.setShooter(guard);
            world.playSound(guard.getLocation(), Sound.ENTITY_SKELETON_SHOOT, 0.8F, 1.0F);
        } else {
            guard.getPathfinder().moveTo(threat, 1.15);
            if (distSq <= 6.25) {
                threat.damage(5.0, guard);
                world.playSound(guard.getLocation(), Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.7F, 1.0F);
            }
        }
    }

    private void tickFirefighter(Mob firefighter) {
        Location loc = firefighter.getLocation();
        World world = loc.getWorld();
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -5; dz <= 5; dz++) {
                    Block block = loc.clone().add(dx, dy, dz).getBlock();
                    if (block.getType() == Material.FIRE || block.getType() == Material.SOUL_FIRE) {
                        block.setType(Material.AIR);
                        world.playSound(block.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.8F, 1.0F);
                    }
                }
            }
        }
        for (Entity nearby : world.getNearbyEntities(loc, 8, 4, 8)) {
            if (nearby instanceof LivingEntity living && living.getFireTicks() > 0) {
                living.setFireTicks(0);
                living.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 200, 0));
            }
        }
    }

    private void tickClericAid(Villager cleric) {
        if (tickCounter % 60 != 0) return;
        for (Entity nearby : cleric.getWorld().getNearbyEntities(cleric.getLocation(), 12, 6, 12)) {
            if (nearby instanceof Player player && player.getHealth() < player.getMaxHealth()) {
                if (profiles.hasMedicalInsurance(player, cleric)) {
                    player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + 4.0));
                    player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0));
                    cleric.getWorld().playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5F, 1.4F);
                }
            } else if (nearby instanceof Villager other && other.getHealth() < other.getMaxHealth()) {
                other.setHealth(Math.min(other.getMaxHealth(), other.getHealth() + 4.0));
            }
        }
    }

    private void tickFamilySupport(Mob villager) {
        UUID spouseId = profiles.getSpouseUuid(villager).orElse(null);
        if (spouseId == null) return;
        Player spouse = Bukkit.getPlayer(spouseId);
        if (spouse == null || !spouse.getWorld().equals(villager.getWorld())) return;
        if (spouse.getLocation().distanceSquared(villager.getLocation()) > 256.0) return;

        // Calm injured spouse
        if (spouse.getHealth() < spouse.getMaxHealth() * 0.5) {
            spouse.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0));
            spouse.sendMessage(Component.text(profiles.getFullName(villager)
                    + ": I'm right here with you, my love—take a deep breath.", NamedTextColor.LIGHT_PURPLE));
        }
    }
}
