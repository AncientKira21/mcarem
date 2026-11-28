package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;
import java.util.UUID;

public final class ItemAndRecipeManager implements Listener {
    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;

    public ItemAndRecipeManager(MCAremServerPlugin plugin, VillagerProfileManager profiles) {
        this.plugin = plugin;
        this.profiles = profiles;
    }

    public ItemStack createMcaItem(String id, Material material, String displayName, NamedTextColor color, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(displayName, color));
            meta.lore(lore.stream().map(l -> Component.text(l, NamedTextColor.GRAY)).toList());
            meta.getPersistentDataContainer().set(plugin.key("mca_item"), PersistentDataType.STRING, id);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public String getMcaItemId(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return "";
        return stack.getItemMeta().getPersistentDataContainer().getOrDefault(plugin.key("mca_item"), PersistentDataType.STRING, "");
    }

    public ItemStack createBabyItem(boolean boy, String babyName, UUID father, UUID mother) {
        ItemStack stack = createMcaItem(
                boy ? "baby_boy" : "baby_girl",
                boy ? Material.LIGHT_BLUE_DYE : Material.PINK_DYE,
                (boy ? "Baby Boy: " : "Baby Girl: ") + babyName,
                boy ? NamedTextColor.AQUA : NamedTextColor.LIGHT_PURPLE,
                List.of("Age: 0 / 100%", "Shift + Right-Click ground when 100% to grow up!")
        );
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(plugin.key("baby_name"), PersistentDataType.STRING, babyName);
            pdc.set(plugin.key("baby_gender"), PersistentDataType.STRING, boy ? "MALE" : "FEMALE");
            pdc.set(plugin.key("baby_age_ticks"), PersistentDataType.INTEGER, 0);
            if (father != null) pdc.set(plugin.key("baby_father"), PersistentDataType.STRING, father.toString());
            if (mother != null) pdc.set(plugin.key("baby_mother"), PersistentDataType.STRING, mother.toString());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public void registerRecipes() {
        if (!plugin.getConfig().getBoolean("enable-custom-recipes", true)) return;

        registerRingRecipe("wedding_ring", Material.GOLD_INGOT, Material.DIAMOND,
                createMcaItem("wedding_ring", Material.GOLD_NUGGET, "Wedding Ring", NamedTextColor.GOLD,
                        List.of("Propose to a villager at 100+ Hearts!")));
        registerRingRecipe("engagement_ring", Material.GOLD_INGOT, Material.EMERALD,
                createMcaItem("engagement_ring", Material.SUNFLOWER, "Engagement Ring", NamedTextColor.GREEN,
                        List.of("Halves hearts needed for marriage (50+ Hearts)!")));
        registerRingRecipe("matchmakers_ring", Material.COPPER_INGOT, Material.ROSE_BUSH,
                createMcaItem("matchmakers_ring", Material.POPPY, "Matchmaker's Ring", NamedTextColor.LIGHT_PURPLE,
                        List.of("Marry two nearby villagers to each other!")));
        registerRingRecipe("blueprint", Material.PAPER, Material.BLUE_DYE,
                createMcaItem("blueprint", Material.FILLED_MAP, "Village Blueprint", NamedTextColor.AQUA,
                        List.of("Right-click to view Village Ranks, Taxes, Buildings & Policies!")));
        registerRingRecipe("whistle", Material.IRON_INGOT, Material.GOLD_NUGGET,
                createMcaItem("whistle", Material.GOAT_HORN, "Villager Whistle", NamedTextColor.YELLOW,
                        List.of("Right-click to call family or following villagers!")));
        registerRingRecipe("villager_tracker", Material.COMPASS, Material.EMERALD,
                createMcaItem("villager_tracker", Material.RECOVERY_COMPASS, "Villager Tracker", NamedTextColor.GREEN,
                        List.of("Right-click to locate villagers!")));
        registerRingRecipe("staff_of_life", Material.BLAZE_ROD, Material.NETHER_STAR,
                createMcaItem("staff_of_life", Material.END_ROD, "Staff of Life", NamedTextColor.LIGHT_PURPLE,
                        List.of("Right-click a Grave / Tombstone to revive a deceased villager!")));
        registerRingRecipe("scythe", Material.DIAMOND_HOE, Material.BONE_BLOCK,
                createMcaItem("scythe", Material.NETHERITE_HOE, "Grim Reaper's Scythe", NamedTextColor.DARK_PURPLE,
                        List.of("Summon the Grim Reaper or harvest souls for revival!")));
    }

    private void registerRingRecipe(String keyName, Material edge, Material center, ItemStack result) {
        NamespacedKey key = plugin.key("recipe_" + keyName);
        if (Bukkit.getRecipe(key) != null) return;
        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(" E ", "ECE", " E ");
        recipe.setIngredient('E', edge);
        recipe.setIngredient('C', center);
        Bukkit.addRecipe(recipe);
    }

    public void tickBabyItems() {
        int maxTicks = Math.max(200, plugin.getConfig().getInt("baby-grow-up-ticks", 12000));
        for (Player player : Bukkit.getOnlinePlayers()) {
            for (ItemStack stack : player.getInventory().getContents()) {
                String id = getMcaItemId(stack);
                if (!"baby_boy".equals(id) && !"baby_girl".equals(id)) continue;
                ItemMeta meta = stack.getItemMeta();
                if (meta == null) continue;
                PersistentDataContainer pdc = meta.getPersistentDataContainer();
                int ticks = pdc.getOrDefault(plugin.key("baby_age_ticks"), PersistentDataType.INTEGER, 0) + 20;
                pdc.set(plugin.key("baby_age_ticks"), PersistentDataType.INTEGER, Math.min(maxTicks, ticks));
                int pct = Math.min(100, (ticks * 100) / maxTicks);
                meta.lore(List.of(
                        Component.text("Age: " + pct + "%", pct >= 100 ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                        Component.text(pct >= 100
                                ? "Ready! Shift + Right-Click ground to spawn child villager!"
                                : "Keep in inventory to grow!", NamedTextColor.YELLOW)
                ));
                stack.setItemMeta(meta);
            }
        }
    }

    @EventHandler
    public void onUseMcaItem(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        ItemStack stack = player.getInventory().getItemInMainHand();
        String itemId = getMcaItemId(stack);
        if (itemId.isEmpty()) return;

        switch (itemId) {
            case "blueprint" -> {
                event.setCancelled(true);
                plugin.getInteractionListener().openBlueprintHub(player);
            }
            case "whistle" -> {
                event.setCancelled(true);
                plugin.getInteractionListener().openWhistleMenu(player);
            }
            case "villager_tracker" -> {
                event.setCancelled(true);
                plugin.getInteractionListener().openTrackerMenu(player);
            }
            case "baby_boy", "baby_girl" -> {
                event.setCancelled(true);
                if (event.getAction() == Action.RIGHT_CLICK_BLOCK && player.isSneaking() && event.getClickedBlock() != null) {
                    ItemMeta meta = stack.getItemMeta();
                    if (meta == null) return;
                    PersistentDataContainer pdc = meta.getPersistentDataContainer();
                    int ticks = pdc.getOrDefault(plugin.key("baby_age_ticks"), PersistentDataType.INTEGER, 0);
                    int maxTicks = Math.max(200, plugin.getConfig().getInt("baby-grow-up-ticks", 12000));
                    if (ticks < maxTicks && !player.isOp()) {
                        player.sendMessage(Component.text("Your baby is still too young to grow up!", NamedTextColor.YELLOW));
                        return;
                    }
                    Location spawnLoc = event.getClickedBlock().getLocation().add(0.5, 1.0, 0.5);
                    Villager child = spawnLoc.getWorld().spawn(spawnLoc, Villager.class);
                    child.setBaby();
                    profiles.ensureProfile(child);
                    String babyName = pdc.getOrDefault(plugin.key("baby_name"), PersistentDataType.STRING, "Child");
                    String gender = pdc.getOrDefault(plugin.key("baby_gender"), PersistentDataType.STRING, "MALE");
                    profiles.setNameParts(child, babyName, player.getName());
                    child.getPersistentDataContainer().set(plugin.key("gender"), PersistentDataType.STRING, gender);
                    String father = pdc.get(plugin.key("baby_father"), PersistentDataType.STRING);
                    String mother = pdc.get(plugin.key("baby_mother"), PersistentDataType.STRING);
                    if (father != null) child.getPersistentDataContainer().set(plugin.key("father_uuid"), PersistentDataType.STRING, father);
                    if (mother != null) child.getPersistentDataContainer().set(plugin.key("mother_uuid"), PersistentDataType.STRING, mother);
                    profiles.setHearts(child, player, 100);
                    stack.setAmount(stack.getAmount() - 1);
                    player.sendMessage(Component.text(profiles.getFullName(child) + " has grown into a child villager!", NamedTextColor.GREEN));
                }
            }
            case "staff_of_life" -> {
                event.setCancelled(true);
                Block clicked = event.getClickedBlock();
                if (clicked != null && clicked.getState() instanceof Sign sign) {
                    String victimId = sign.getPersistentDataContainer().get(plugin.key("grave_victim"), PersistentDataType.STRING);
                    if (victimId != null && profiles.reviveVillager(player, victimId, clicked.getLocation().add(0.5, 0.0, 0.5))) {
                        clicked.setType(Material.AIR);
                        clicked.getWorld().strikeLightningEffect(clicked.getLocation());
                        player.sendMessage(Component.text("Revived villager from tombstone and cleaned up natural corpse!", NamedTextColor.LIGHT_PURPLE));
                        return;
                    }
                }
                plugin.getInteractionListener().openReviverMenu(player);
            }
            case "scythe" -> {
                if (event.getAction() == Action.RIGHT_CLICK_BLOCK && player.isSneaking() && event.getClickedBlock() != null) {
                    event.setCancelled(true);
                    Location spawnLoc = event.getClickedBlock().getLocation().add(0.5, 1.0, 0.5);
                    WitherSkeleton reaper = spawnLoc.getWorld().spawn(spawnLoc, WitherSkeleton.class);
                    reaper.customName(Component.text("Grim Reaper", NamedTextColor.DARK_PURPLE));
                    reaper.setCustomNameVisible(true);
                    reaper.getPersistentDataContainer().set(plugin.key("grim_reaper"), PersistentDataType.BYTE, (byte) 1);
                    if (reaper.getEquipment() != null) {
                        reaper.getEquipment().setItemInMainHand(new ItemStack(Material.NETHERITE_HOE));
                    }
                    spawnLoc.getWorld().strikeLightningEffect(spawnLoc);
                    player.sendMessage(Component.text("The Grim Reaper has been summoned!", NamedTextColor.DARK_PURPLE));
                }
            }
        }
    }

    @EventHandler
    public void onGrimReaperOrVillagerDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        if (entity.getPersistentDataContainer().getOrDefault(plugin.key("grim_reaper"), PersistentDataType.BYTE, (byte) 0) != 0) {
            event.getDrops().add(createMcaItem("staff_of_life", Material.END_ROD, "Staff of Life", NamedTextColor.LIGHT_PURPLE,
                    List.of("Dropped by the Grim Reaper! Revives deceased villagers!")));
            return;
        }

        if (entity instanceof Villager villager) {
            profiles.recordDeceased(villager);
            // Place a Tombstone sign at death location
            Block graveBlock = villager.getLocation().getBlock();
            if (graveBlock.getType().isAir()) {
                graveBlock.setType(Material.OAK_SIGN);
                if (graveBlock.getState() instanceof Sign sign) {
                    sign.getSide(Side.FRONT).line(0, Component.text("R.I.P.", NamedTextColor.DARK_GRAY));
                    sign.getSide(Side.FRONT).line(1, Component.text(profiles.getFullName(villager), NamedTextColor.BLACK));
                    sign.getPersistentDataContainer().set(plugin.key("grave_victim"), PersistentDataType.STRING, villager.getUniqueId().toString());
                    sign.update();
                }
                if (plugin.getConfig().getBoolean("enable-corpses", false)) {
                    Block below = graveBlock.getLocation().add(0, -2, 0).getBlock();
                    if (below.getType() == Material.DIRT || below.getType() == Material.GRASS_BLOCK) {
                        below.setType(Material.COARSE_DIRT);
                    }
                }
            }
        }
    }
}
