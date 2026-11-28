package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.entity.Villager;
import org.bukkit.entity.ZombieVillager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class JockeyAndConversionListener implements Listener {
    private static final Set<Material> CHICKEN_TAME_ITEMS = Set.of(
            Material.WHEAT_SEEDS, Material.MELON_SEEDS, Material.PUMPKIN_SEEDS,
            Material.BEETROOT_SEEDS, Material.TORCHFLOWER_SEEDS, Material.PITCHER_POD
    );
    private static final Set<Material> SPIDER_TAME_ITEMS = Set.of(
            Material.ROTTEN_FLESH, Material.STRING, Material.MUTTON,
            Material.BEEF, Material.PORKCHOP, Material.CHICKEN, Material.RABBIT
    );
    private static final Set<Material> HOGLIN_TAME_ITEMS = Set.of(
            Material.CRIMSON_FUNGUS, Material.CRIMSON_ROOTS, Material.NETHER_WART,
            Material.APPLE, Material.CARROT, Material.GOLDEN_CARROT
    );

    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;
    private final Random random = new Random();

    public JockeyAndConversionListener(MCAremServerPlugin plugin, VillagerProfileManager profiles) {
        this.plugin = plugin;
        this.profiles = profiles;
    }

    public boolean isJockeyMount(Entity entity) {
        return entity instanceof Chicken || entity instanceof Spider || entity instanceof org.bukkit.entity.Hoglin;
    }

    public boolean isTamedMount(Entity entity) {
        return isJockeyMount(entity) && entity.getPersistentDataContainer()
                .getOrDefault(plugin.key("tamed_mount"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    public boolean isSaddledMount(Entity entity) {
        return isJockeyMount(entity) && entity.getPersistentDataContainer()
                .getOrDefault(plugin.key("saddled_mount"), PersistentDataType.BYTE, (byte) 0) != 0;
    }

    @EventHandler
    public void onPlayerInteractJockeyMount(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Entity clicked = event.getRightClicked();
        if (!(clicked instanceof Mob mob) || !isJockeyMount(mob) || !mob.isValid()) return;
        if (mob instanceof Chicken chicken && !chicken.isAdult()) return;

        Player player = event.getPlayer();
        ItemStack held = player.getInventory().getItemInMainHand();

        // Taming Chicken or Spider
        if (!isTamedMount(mob) && isTameFood(mob, held.getType())) {
            event.setCancelled(true);
            if (player.getGameMode() != GameMode.CREATIVE) {
                held.setAmount(held.getAmount() - 1);
            }
            if (random.nextInt(3) == 0) {
                tameMount(mob, player);
                mob.getWorld().spawnParticle(Particle.HEART, mob.getLocation().add(0, 0.8, 0), 7, 0.3, 0.3, 0.3);
                player.sendMessage(Component.text("You tamed the " + mob.getType().name().toLowerCase() + "! Put a saddle on it to ride!", NamedTextColor.GREEN));
            } else {
                mob.getWorld().spawnParticle(Particle.SMOKE, mob.getLocation().add(0, 0.8, 0), 5, 0.2, 0.2, 0.2);
            }
            return;
        }

        // Putting a Saddle on a Chicken or tamed Spider
        if (held.getType() == Material.SADDLE && !isSaddledMount(mob) && (mob instanceof Chicken || isTamedMount(mob))) {
            event.setCancelled(true);
            tameMount(mob, player);
            if (player.getGameMode() != GameMode.CREATIVE) {
                held.setAmount(held.getAmount() - 1);
            }
            mob.getPersistentDataContainer().set(plugin.key("saddled_mount"), PersistentDataType.BYTE, (byte) 1);
            mob.getWorld().playSound(mob.getLocation(), Sound.ENTITY_HORSE_SADDLE, 0.6F, 1.0F);
            player.sendMessage(Component.text("Saddled " + mob.getType().name().toLowerCase() + "!", NamedTextColor.GOLD));
            return;
        }

        // Mounting a saddled Chicken or Spider (players of any size can ride both!)
        if (isSaddledMount(mob) && !player.isSneaking() && held.getType().isAir() && mob.getPassengers().size() < 2) {
            event.setCancelled(true);
            mob.setTarget(null);
            mob.addPassenger(player);
        }
    }

    private boolean isTameFood(Mob mob, Material mat) {
        if (mob instanceof Chicken) return CHICKEN_TAME_ITEMS.contains(mat);
        if (mob instanceof Spider) return SPIDER_TAME_ITEMS.contains(mat);
        if (mob instanceof org.bukkit.entity.Hoglin) return HOGLIN_TAME_ITEMS.contains(mat);
        return false;
    }

    private void tameMount(Mob mob, Player owner) {
        mob.getPersistentDataContainer().set(plugin.key("tamed_mount"), PersistentDataType.BYTE, (byte) 1);
        mob.getPersistentDataContainer().set(plugin.key("mount_owner"), PersistentDataType.STRING, owner.getUniqueId().toString());
        mob.setTarget(null);
        if (mob instanceof org.bukkit.entity.Hoglin hoglin) {
            hoglin.setImmuneToZombification(true);
        }
        mob.setPersistent(true);
    }

    @EventHandler
    public void onSpiderTarget(EntityTargetLivingEntityEvent event) {
        if ((event.getEntity() instanceof Spider || event.getEntity() instanceof org.bukkit.entity.Hoglin)
                && isTamedMount(event.getEntity())) {
            if (event.getTarget() instanceof Player
                    || event.getTarget() instanceof Villager
                    || event.getTarget() instanceof org.bukkit.entity.IronGolem
                    || isTamedMount(event.getTarget())) {
                event.setCancelled(true);
            }
        } else if (event.getEntity() instanceof org.bukkit.entity.IronGolem && isTamedMount(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onRiderAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof LivingEntity rider) || !(event.getEntity() instanceof LivingEntity victim)) return;
        if (!(rider.getVehicle() instanceof Mob mount) || !isSaddledMount(mount)) return;
        if (victim == mount || victim == rider || isTamedMount(victim)) return;
        if (!(mount instanceof org.bukkit.entity.Hoglin || mount instanceof Spider)) return;

        mount.setTarget(victim);
        if (mount.getLocation().distanceSquared(victim.getLocation()) <= 9.0) {
            boolean isHoglin = mount instanceof org.bukkit.entity.Hoglin;
            double damage = isHoglin ? 8.0 : 3.0;
            victim.damage(damage, mount);
            if (isHoglin) {
                Vector push = victim.getLocation().toVector().subtract(mount.getLocation().toVector()).setY(0);
                if (push.lengthSquared() > 0.001) {
                    push.normalize().multiply(0.65);
                }
                victim.setVelocity(push.setY(0.4));
                mount.getWorld().playSound(mount.getLocation(), Sound.ENTITY_HOGLIN_ATTACK, 0.9F, 1.0F);
            } else {
                mount.getWorld().playSound(mount.getLocation(), Sound.ENTITY_SPIDER_AMBIENT, 0.8F, 1.15F);
            }
        }
    }

    @EventHandler
    public void onChickenJockeyFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        Entity entity = event.getEntity();
        if (entity instanceof Chicken && isSaddledMount(entity)) {
            event.setCancelled(true);
        } else if (entity.getVehicle() instanceof Chicken chicken && isSaddledMount(chicken)) {
            event.setCancelled(true);
        }
    }

    /**
     * Preserve jobs, XP, armor, and held items in the villager's inventory when cured!
     */
    @EventHandler
    public void onZombieVillagerCure(EntityTransformEvent event) {
        if (event.getTransformReason() != EntityTransformEvent.TransformReason.CURED) return;
        if (!(event.getEntity() instanceof ZombieVillager zombie)) return;
        if (!(event.getTransformedEntity() instanceof Villager cured)) return;

        Villager.Profession savedProfession = zombie.getVillagerProfession();
        Villager.Type savedType = zombie.getVillagerType();

        // Capture all 6 equipment slots (armor + mainhand + offhand) before vanilla clears/drops them
        List<ItemStack> preservedItems = new ArrayList<>();
        EntityEquipment zombieEq = zombie.getEquipment();
        EntityEquipment curedEq = cured.getEquipment();
        if (zombieEq != null) {
            for (EquipmentSlot slot : new EquipmentSlot[]{
                    EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
                    EquipmentSlot.HAND, EquipmentSlot.OFF_HAND
            }) {
                ItemStack item = zombieEq.getItem(slot);
                if (item != null && !item.getType().isAir()) {
                    ItemStack copy = item.clone();
                    preservedItems.add(copy);
                    zombieEq.setItem(slot, new ItemStack(Material.AIR));
                    if (curedEq != null) {
                        curedEq.setItem(slot, copy.clone());
                        curedEq.setDropChance(slot, 0.0F);
                    }
                }
            }
        }

        // Put armor and held items into the cured villager's inventory
        Inventory villagerInv = cured.getInventory();
        for (ItemStack stack : preservedItems) {
            villagerInv.addItem(stack.clone());
        }

        // Preserve job and ensure XP >= 1 so the cured villager never loses its profession
        if (savedProfession != null) {
            cured.setVillagerType(savedType);
            cured.setProfession(savedProfession);
            if (savedProfession != Villager.Profession.NONE && savedProfession != Villager.Profession.NITWIT) {
                cured.setVillagerExperience(Math.max(1, cured.getVillagerExperience()));
            }
        }
        profiles.ensureProfile(cured);
    }

    @EventHandler
    public void onVillagerDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof Villager villager) {
            profiles.recordDeceased(villager);
        }
    }

    public void tickMounts() {
        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (!(entity instanceof Mob mount) || !isSaddledMount(mount) || mount.getPassengers().isEmpty()) {
                    continue;
                }
                Entity first = mount.getPassengers().getFirst();
                if (first instanceof Player player) {
                    Vector dir = player.getLocation().getDirection().setY(0);
                    if (dir.lengthSquared() > 0.001) {
                        dir.normalize();
                        double speed = mount instanceof Spider ? 0.28 : 0.22;
                        Vector vel = mount.getVelocity();
                        mount.setVelocity(new Vector(dir.getX() * speed, vel.getY(), dir.getZ() * speed));
                        mount.setRotation(player.getLocation().getYaw(), player.getLocation().getPitch() * 0.5F);
                    }
                }

                // Spider Jockey bonus: climb walls!
                if (mount instanceof Spider spider && isNearWall(spider)) {
                    Vector vel = spider.getVelocity();
                    spider.setVelocity(new Vector(vel.getX(), Math.max(vel.getY(), 0.22), vel.getZ()));
                    spider.setFallDistance(0.0F);
                    for (Entity p : spider.getPassengers()) {
                        p.setFallDistance(0.0F);
                    }
                }

                // Chicken Jockey bonus: feather slow-fall gliding and no fall damage!
                if (mount instanceof Chicken chicken) {
                    chicken.setFallDistance(0.0F);
                    for (Entity p : chicken.getPassengers()) {
                        p.setFallDistance(0.0F);
                    }
                    Vector vel = chicken.getVelocity();
                    if (!chicken.isOnGround() && vel.getY() < 0) {
                        chicken.setVelocity(new Vector(vel.getX(), Math.max(vel.getY() * 0.6, -0.18), vel.getZ()));
                    }
                }

                // Hoglin bonus: Fire Resistance for riders + charge knockback!
                if (mount instanceof org.bukkit.entity.Hoglin hoglin) {
                    for (Entity p : hoglin.getPassengers()) {
                        if (p instanceof LivingEntity rider) {
                            rider.addPotionEffect(new org.bukkit.potion.PotionEffect(
                                    org.bukkit.potion.PotionEffectType.FIRE_RESISTANCE, 60, 0, true, false));
                        }
                    }
                    if (hoglin.getVelocity().lengthSquared() > 0.015) {
                        for (Entity nearby : hoglin.getNearbyEntities(0.8, 0.8, 0.8)) {
                            if (nearby instanceof org.bukkit.entity.Monster monster && monster.isValid()) {
                                monster.damage(6.0, hoglin);
                                monster.setVelocity(hoglin.getLocation().getDirection().multiply(0.9).setY(0.35));
                            }
                        }
                    }
                }
            }
        }
    }

    private boolean isNearWall(Spider spider) {
        var loc = spider.getLocation();
        double r = 0.65;
        return loc.clone().add(r, 0.2, 0).getBlock().getType().isSolid()
                || loc.clone().add(-r, 0.2, 0).getBlock().getType().isSolid()
                || loc.clone().add(0, 0.2, r).getBlock().getType().isSolid()
                || loc.clone().add(0, 0.2, -r).getBlock().getType().isSolid();
    }
}
