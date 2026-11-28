package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.PiglinAbstract;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class InteractionMenuListener implements Listener {
    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;
    private final ItemAndRecipeManager items;
    private final GiftAndDialogueEngine dialogue;
    private final JockeyAndConversionListener jockeyListener;

    public InteractionMenuListener(
            MCAremServerPlugin plugin,
            VillagerProfileManager profiles,
            ItemAndRecipeManager items,
            GiftAndDialogueEngine dialogue,
            JockeyAndConversionListener jockeyListener
    ) {
        this.plugin = plugin;
        this.profiles = profiles;
        this.items = items;
        this.dialogue = dialogue;
        this.jockeyListener = jockeyListener;
    }

    public record MenuSession(Kind kind, UUID targetEntityId, String page) implements InventoryHolder {
        public enum Kind { INTERACT, CHORES, EDITOR, BLUEPRINT, POLICIES, WHISTLE, TRACKER, REVIVER }

        @Override
        public Inventory getInventory() {
            return null;
        }
    }

    @EventHandler
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Entity rightClicked = event.getRightClicked();
        if (!(rightClicked instanceof LivingEntity target) || !profiles.isSupportedSocialEntity(target)) return;

        Player player = event.getPlayer();
        ItemStack held = player.getInventory().getItemInMainHand();
        String itemId = items.getMcaItemId(held);

        if ("villager_editor".equals(itemId) || held.getType() == Material.NAME_TAG) {
            event.setCancelled(true);
            openEditorScreen(player, target, "general");
            return;
        }

        if ("wedding_ring".equals(itemId) || "engagement_ring".equals(itemId)
                || "matchmakers_ring".equals(itemId) || "divorce_papers".equals(itemId)) {
            event.setCancelled(true);
            dialogue.giveHeldGift(player, target);
            return;
        }

        // Bedrock (Geyser/Floodgate) players can open the MCA menu by sneaking OR by interacting with an empty hand / stick
        boolean bedrockEasyOpen = GeyserFloodgateBridge.isBedrockPlayer(player)
                && (held.getType().isAir() || held.getType() == Material.STICK);
        if (player.isSneaking() || bedrockEasyOpen) {
            event.setCancelled(true);
            openInteractMenu(player, target);
        }
    }

    private boolean isAdult(LivingEntity target) {
        if (target instanceof Ageable ageable && !ageable.isAdult()) return false;
        if (target instanceof PiglinAbstract piglin && !piglin.isAdult()) return false;
        return true;
    }

    public void openInteractMenu(Player player, LivingEntity target) {
        profiles.ensureProfile(target);
        boolean adult = isAdult(target);
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.INTERACT, target.getUniqueId(), "main"),
                45,
                Component.text(profiles.getFullName(target) + " | ❤ " + profiles.getHearts(target, player)
                        + " | Mood: " + profiles.getMood(target))
        );

        // Row 1: Social Interactions
        inv.setItem(1, button(Material.EMERALD, "Chat", List.of("Have a friendly chat")));
        inv.setItem(2, button(Material.COOKIE, "Joke", List.of("Tell a witty joke")));
        inv.setItem(3, button(Material.FEATHER, "Shake Hands", List.of("Greet politely")));
        inv.setItem(4, button(Material.WRITTEN_BOOK, "Tell Story", List.of("Share an adventure story")));
        inv.setItem(5, button(Material.POPPY, "Flirt", List.of("Playful compliment / flirt")));
        inv.setItem(6, button(Material.GOLDEN_APPLE, "Hug", List.of("Give a warm hug")));
        inv.setItem(7, button(Material.ROSE_BUSH, "Kiss", List.of("Give an affectionate kiss")));

        // Row 2: Gifts, Marriage, Procreate, Family Tree
        inv.setItem(10, button(Material.CHEST, "Give Held Gift", List.of("Gives the item in your main hand!", "Favorite food: " + profiles.getFavoriteFood(target))));
        if (adult) {
            inv.setItem(11, button(Material.PINK_DYE, "Procreate (Have Baby)", List.of("Requires married spouse & 100+ Hearts")));
        }
        if (profiles.canBreakUpVillagers(player, target)) {
            inv.setItem(13, button(Material.SHEARS, "Break Up Couple",
                    List.of("Ends marriage with " + profiles.getSpouseName(target), "Lowers hearts on both (-50) and makes them sad!")));
        }
        inv.setItem(12, button(Material.OAK_SAPLING, "Family & Profile Info", List.of(
                "Spouse: " + profiles.getSpouseName(target),
                "Personality: " + profiles.getPersonality(target),
                "Role: " + profiles.getCustomRole(target)
        )));

        // Row 2 Right: Movement Orders
        inv.setItem(14, button(Material.COMPASS, "Follow Me", List.of("Current: " + profiles.getMoveState(target))));
        inv.setItem(15, button(Material.OAK_FENCE, "Stay Here", List.of("Current: " + profiles.getMoveState(target))));
        inv.setItem(16, button(Material.LEATHER_BOOTS, "Move Freely", List.of("Current: " + profiles.getMoveState(target))));

        // Row 3: Work, Chores, Mounts, Armor, Insurance, Editor
        inv.setItem(28, button(Material.CRAFTING_TABLE, "Assign Job / Workplace", List.of("Preserves Follow and Stay status!")));
        inv.setItem(29, button(Material.IRON_HOE, "Chores (Harvest/Chop/Fish/Hunt/Prospect)", List.of("Current Chore: " + profiles.getChore(target))));
        inv.setItem(30, button(Material.IRON_CHESTPLATE, "Toggle Wear Armor (" + (profiles.isWearingArmor(target) ? "ON" : "OFF") + ")",
                List.of("Equips armor & weapons from villager inventory")));
        inv.setItem(31, button(Material.SADDLE, "Ride Mount (Chicken / Spider / Horse)", List.of(
                profiles.isSmallRider(target)
                        ? "Toddler/Child/Dwarfism -> Chicken Jockey preferred!"
                        : "Older Villager -> Spider Jockey or Horse!"
        )));
        inv.setItem(32, button(Material.GOLDEN_CARROT, "Medical Insurance (Cleric)", List.of("Buy 24h Cleric healing coverage (5 Emeralds)")));
        inv.setItem(33, button(Material.IRON_SWORD, "Hire as Guard / Archer / Firefighter", List.of("Cycle combat & rescue role")));
        inv.setItem(34, button(Material.WRITABLE_BOOK, "Villager Editor", List.of("Open MCA Lite Villager Editor")));

        player.openInventory(inv);
    }

    public void openChoresMenu(Player player, LivingEntity target) {
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.CHORES, target.getUniqueId(), "chores"),
                27,
                Component.text("Assign Chore - " + profiles.getFullName(target))
        );
        inv.setItem(10, button(Material.WHEAT, "Harvesting / Farming", List.of("Harvests mature crops & replants")));
        inv.setItem(11, button(Material.IRON_AXE, "Chopping Wood", List.of("Chops nearby logs")));
        inv.setItem(12, button(Material.FISHING_ROD, "Fishing", List.of("Catches fish near water")));
        inv.setItem(13, button(Material.BOW, "Hunting", List.of("Hunts nearby wild animals")));
        inv.setItem(14, button(Material.IRON_PICKAXE, "Prospecting / Mining", List.of("Alerts you to nearby ores")));
        inv.setItem(16, button(Material.BARRIER, "Stop Working", List.of("Clears active chore")));
        inv.setItem(22, button(Material.ARROW, "Back", List.of("Return to interaction menu")));
        player.openInventory(inv);
    }

    public void openEditorScreen(Player player, LivingEntity target, String page) {
        profiles.ensureProfile(target);
        boolean isIronGolem = target instanceof IronGolem;
        boolean canChangeProfession = target instanceof Villager;

        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.EDITOR, target.getUniqueId(), page),
                36,
                Component.text("Villager Editor - " + profiles.getFullName(target))
        );

        // Top tabs matching VillagerEditorScreen: General, Character (greyed out), Personality, Traits, Misc
        inv.setItem(0, button("general".equals(page) ? Material.ENCHANTED_BOOK : Material.BOOK, "Tab: General", List.of("Click to view General tab")));
        inv.setItem(1, button(Material.GRAY_STAINED_GLASS_PANE, "Tab: Character (Disabled)", List.of("Greyed out for Piglin, Villager & Iron Golem")));
        inv.setItem(2, button("personality".equals(page) ? Material.ENCHANTED_BOOK : Material.BOOK, "Tab: Personality", List.of("Click to view Personality tab")));
        inv.setItem(3, button("traits".equals(page) ? Material.ENCHANTED_BOOK : Material.BOOK, "Tab: Traits", List.of("Click to view Traits tab")));
        inv.setItem(4, button("misc".equals(page) ? Material.ENCHANTED_BOOK : Material.BOOK, "Tab: Misc / Jobs", List.of("Click to view Misc & Professions")));

        switch (page) {
            case "general" -> {
                inv.setItem(10, button(Material.NAME_TAG, "Randomize Name", List.of("Current: " + profiles.getFullName(target), "Preserves Follow/Stay status!")));
                if (!isIronGolem) {
                    boolean baby = (target instanceof Ageable a && !a.isAdult()) || (target instanceof PiglinAbstract p && !p.isAdult());
                    inv.setItem(12, button(Material.CLOCK, "Age Slider: " + (baby ? "Child / Toddler" : "Adult"), List.of("Click to toggle Child / Adult age")));
                }
                inv.setItem(14, button(Material.RED_DYE, "Hearts: " + profiles.getHearts(target, player), List.of("Left-click: +10 | Right-click: -10")));
                inv.setItem(16, button(Material.SUNFLOWER, "Mood: " + profiles.getMood(target), List.of("Left-click: +5 | Right-click: -5")));
            }
            case "personality" -> {
                inv.setItem(13, button(Material.NETHER_STAR, "Personality: " + profiles.getPersonality(target), List.of("Click to cycle villager personality")));
            }
            case "traits" -> {
                boolean dwarf = profiles.hasDwarfism(target);
                inv.setItem(13, button(dwarf ? Material.LIME_DYE : Material.GRAY_DYE,
                        "Trait: Dwarfism (" + (dwarf ? "ON" : "OFF") + ")",
                        List.of("Villagers with Dwarfism can ride Chickens (Chicken Jockey)!")));
            }
            case "misc" -> {
                if (canChangeProfession && target instanceof Villager villager) {
                    inv.setItem(11, button(Material.EMERALD_BLOCK, "Cycle Villager Profession",
                            List.of("Current: " + villager.getProfession().key().asString(), "Preserves Follow & Stay status!")));
                    inv.setItem(13, button(Material.IRON_SWORD, "Cycle MCA Role (" + profiles.getCustomRole(target) + ")",
                            List.of("NONE -> GUARD -> ARCHER -> FIREFIGHTER -> OUTLAW")));
                    inv.setItem(15, button(Material.SKELETON_SKULL, "Toggle Outlaw (" + (profiles.isOutlaw(target) ? "ON" : "OFF") + ")",
                            List.of("Outlaws can be pardoned by guards if policy is ON")));
                } else {
                    inv.setItem(13, button(Material.BARRIER, "Professions Locked",
                            List.of("Professions cannot be changed for Piglins and Iron Golems!")));
                }
            }
        }

        inv.setItem(31, button(Material.OAK_DOOR, "Done", List.of("Save & Close (Preserves Follow/Stay state!)")));
        player.openInventory(inv);
    }

    public void openBlueprintHub(Player player) {
        long villagerCount = player.getWorld().getLivingEntities().stream().filter(Villager.class::isInstance).count();
        long guardCount = player.getWorld().getLivingEntities().stream().filter(profiles::isGuard).count();
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.BLUEPRINT, player.getUniqueId(), "hub"),
                27,
                Component.text("MCA Lite Blueprint - Rank: " + profiles.getPlayerRankTitle(player))
        );
        inv.setItem(10, button(Material.BELL, "Village Overview", List.of(
                "Population: " + villagerCount + " Villagers",
                "Active Guards: " + guardCount,
                "Your Rank: " + profiles.getPlayerRankTitle(player)
        )));
        inv.setItem(12, button(Material.PAPER, "Village Policies", List.of("Configure Outlaw Pardons, Horse Borrowing, Guards & Beds")));
        inv.setItem(14, button(Material.GOAT_HORN, "Villager Whistle", List.of("Call your following villagers or spouse to you")));
        inv.setItem(16, button(Material.END_ROD, "Graveyard & Revival", List.of("Revive deceased villagers")));
        player.openInventory(inv);
    }

    public void openPoliciesScreen(Player player) {
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.POLICIES, player.getUniqueId(), "policies"),
                27,
                Component.text("Blueprint - Village Policies")
        );

        String[] keys = {"beds", "guards", "clutches", "horses", "pardons"};
        String[] labels = {
                "Ignore Bed Capacity",
                "Automatic Guards",
                "Clutch Override",
                "Allow Horse Borrowing",
                "Villagers Pardon Outlaws"
        };

        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            boolean on = profiles.getPolicy(player.getWorld(), key);
            boolean canEdit = profiles.canEditPolicy(player, key);
            inv.setItem(11 + i, button(
                    on ? Material.LIME_CONCRETE : Material.RED_CONCRETE,
                    labels[i] + ": " + (on ? "ON" : "OFF"),
                    List.of(
                            canEdit ? "Click to toggle policy" : "Requires Mayor rank (or Cheats at any rank)!",
                            "Default for Outlaw Pardons: OFF"
                    )
            ));
        }
        inv.setItem(22, button(Material.ARROW, "Back to Blueprint", List.of("Return to Blueprint Hub")));
        player.openInventory(inv);
    }

    public void openWhistleMenu(Player player) {
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.WHISTLE, player.getUniqueId(), "whistle"),
                27,
                Component.text("MCA Lite - Villager Whistle")
        );
        int slot = 0;
        for (LivingEntity entity : player.getWorld().getLivingEntities()) {
            if (!profiles.isSupportedSocialEntity(entity)) continue;
            boolean following = profiles.getFollowingPlayer(entity).map(player.getUniqueId()::equals).orElse(false);
            boolean spouse = profiles.isMarriedTo(entity, player.getUniqueId());
            if ((following || spouse) && slot < 26) {
                inv.setItem(slot++, button(Material.PLAYER_HEAD, profiles.getFullName(entity),
                        List.of(spouse ? "Spouse" : "Following", "Click to summon to your location!")));
            }
        }
        player.openInventory(inv);
    }

    public void openTrackerMenu(Player player) {
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.TRACKER, player.getUniqueId(), "tracker"),
                27,
                Component.text("MCA Lite - Villager Tracker")
        );
        int slot = 0;
        for (LivingEntity entity : player.getWorld().getLivingEntities()) {
            if (!profiles.isSupportedSocialEntity(entity) || slot >= 27) continue;
            var loc = entity.getLocation();
            inv.setItem(slot++, button(Material.COMPASS, profiles.getFullName(entity),
                    List.of("Location: " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ(),
                            "Click to point your compass here!")));
        }
        player.openInventory(inv);
    }

    public void openReviverMenu(Player player) {
        Inventory inv = Bukkit.createInventory(
                new MenuSession(MenuSession.Kind.REVIVER, player.getUniqueId(), "reviver"),
                27,
                Component.text("MCA Lite - Revive Villagers")
        );
        List<String> deceased = profiles.getDeceasedNames();
        for (int i = 0; i < Math.min(27, deceased.size()); i++) {
            String name = deceased.get(i);
            inv.setItem(i, button(Material.TOTEM_OF_UNDYING, name,
                    List.of("Click to revive " + name + " and remove their natural corpse!")));
        }
        player.openInventory(inv);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuSession session)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) return;
        int slot = event.getRawSlot();

        if (session.kind() == MenuSession.Kind.BLUEPRINT) {
            if (slot == 12) openPoliciesScreen(player);
            else if (slot == 14) openWhistleMenu(player);
            else if (slot == 16) openReviverMenu(player);
            return;
        }

        if (session.kind() == MenuSession.Kind.POLICIES) {
            if (slot == 22) {
                openBlueprintHub(player);
                return;
            }
            String[] keys = {"beds", "guards", "clutches", "horses", "pardons"};
            int idx = slot - 11;
            if (idx >= 0 && idx < keys.length) {
                String key = keys[idx];
                if (!profiles.canEditPolicy(player, key)) {
                    player.sendMessage(Component.text("You need at least Mayor rank (or cheats enabled) to change this policy!", NamedTextColor.RED));
                    return;
                }
                boolean next = !profiles.getPolicy(player.getWorld(), key);
                profiles.setPolicy(player.getWorld(), key, next);
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7F, 1.2F);
                openPoliciesScreen(player);
            }
            return;
        }

        if (session.kind() == MenuSession.Kind.WHISTLE) {
            ItemStack clicked = event.getCurrentItem();
            if (clicked != null && clicked.hasItemMeta() && clicked.getItemMeta().displayName() != null) {
                for (LivingEntity entity : player.getWorld().getLivingEntities()) {
                    if (profiles.isSupportedSocialEntity(entity)
                            && (profiles.isMarriedTo(entity, player.getUniqueId())
                            || profiles.getFollowingPlayer(entity).map(player.getUniqueId()::equals).orElse(false))) {
                        if (entity instanceof Villager v && v.isSleeping()) {
                            v.wakeup();
                        }
                        entity.teleport(player.getLocation());
                    }
                }
                player.playSound(player.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 0.8F, 1.0F);
                player.sendMessage(Component.text("Summoned your villagers!", NamedTextColor.GREEN));
                player.closeInventory();
            }
            return;
        }

        if (session.kind() == MenuSession.Kind.TRACKER) {
            int idx = 0;
            for (LivingEntity entity : player.getWorld().getLivingEntities()) {
                if (!profiles.isSupportedSocialEntity(entity)) continue;
                if (idx == slot) {
                    player.setCompassTarget(entity.getLocation());
                    player.sendMessage(Component.text("Tracking " + profiles.getFullName(entity) + " at ("
                            + entity.getLocation().getBlockX() + ", " + entity.getLocation().getBlockY() + ", "
                            + entity.getLocation().getBlockZ() + ")!", NamedTextColor.GREEN));
                    player.closeInventory();
                    return;
                }
                idx++;
            }
            return;
        }

        if (session.kind() == MenuSession.Kind.REVIVER) {
            List<String> deceased = profiles.getDeceasedNames();
            if (slot >= 0 && slot < deceased.size()) {
                String name = deceased.get(slot);
                if (profiles.reviveVillager(player, name, player.getLocation())) {
                    player.getWorld().strikeLightningEffect(player.getLocation());
                    player.sendMessage(Component.text("Revived " + name + " and cleaned up their natural corpse!", NamedTextColor.GREEN));
                }
                player.closeInventory();
            }
            return;
        }

        Entity found = Bukkit.getEntity(session.targetEntityId());
        if (!(found instanceof LivingEntity target)) {
            player.closeInventory();
            return;
        }

        if (session.kind() == MenuSession.Kind.CHORES) {
            switch (slot) {
                case 10 -> profiles.setChore(target, "HARVEST", player);
                case 11 -> profiles.setChore(target, "CHOP", player);
                case 12 -> profiles.setChore(target, "FISH", player);
                case 13 -> profiles.setChore(target, "HUNT", player);
                case 14 -> profiles.setChore(target, "PROSPECT", player);
                case 16 -> profiles.setChore(target, "NONE", null);
                case 22 -> { openInteractMenu(player, target); return; }
                default -> { return; }
            }
            player.sendMessage(Component.text(profiles.getFullName(target) + " chore set to: " + profiles.getChore(target), NamedTextColor.GREEN));
            openInteractMenu(player, target);
            return;
        }

        if (session.kind() == MenuSession.Kind.INTERACT) {
            switch (slot) {
                case 1 -> { dialogue.performSocialInteraction(player, target, "CHAT"); openInteractMenu(player, target); }
                case 2 -> { dialogue.performSocialInteraction(player, target, "JOKE"); openInteractMenu(player, target); }
                case 3 -> { dialogue.performSocialInteraction(player, target, "SHAKE_HANDS"); openInteractMenu(player, target); }
                case 4 -> { dialogue.performSocialInteraction(player, target, "TELL_STORY"); openInteractMenu(player, target); }
                case 5 -> { dialogue.performSocialInteraction(player, target, "FLIRT"); openInteractMenu(player, target); }
                case 6 -> { dialogue.performSocialInteraction(player, target, "HUG"); openInteractMenu(player, target); }
                case 7 -> { dialogue.performSocialInteraction(player, target, "KISS"); openInteractMenu(player, target); }
                case 10 -> { dialogue.giveHeldGift(player, target); openInteractMenu(player, target); }
                case 11 -> { if (isAdult(target)) { dialogue.procreate(player, target); player.closeInventory(); } }
                case 13 -> { if (profiles.breakUpVillagers(player, target)) { openInteractMenu(player, target); } }
                case 14 -> {
                    profiles.setMoveState(target, "FOLLOW", player);
                    player.sendMessage(Component.text(profiles.getFullName(target) + " is now following you.", NamedTextColor.AQUA));
                    openInteractMenu(player, target);
                }
                case 15 -> {
                    profiles.setMoveState(target, "STAY", player);
                    player.sendMessage(Component.text(profiles.getFullName(target) + " will stay here.", NamedTextColor.YELLOW));
                    openInteractMenu(player, target);
                }
                case 16 -> {
                    profiles.setMoveState(target, "MOVE", player);
                    player.sendMessage(Component.text(profiles.getFullName(target) + " is now moving freely.", NamedTextColor.GREEN));
                    openInteractMenu(player, target);
                }
                case 28 -> {
                    // Assigning a job by yourself preserves Follow and Stay status!
                    if (target instanceof Villager villager) {
                        cycleVillagerProfession(villager);
                        profiles.updateDisplayName(villager);
                        player.sendMessage(Component.text("Assigned job to " + profiles.getFullName(villager)
                                + " (Move state preserved: " + profiles.getMoveState(villager) + ")!", NamedTextColor.GREEN));
                    }
                    openInteractMenu(player, target);
                }
                case 29 -> openChoresMenu(player, target);
                case 30 -> {
                    profiles.setWearingArmor(target, !profiles.isWearingArmor(target));
                    openInteractMenu(player, target);
                }
                case 31 -> {
                    if (target.isInsideVehicle()) {
                        target.leaveVehicle();
                    } else {
                        Entity mount = pickMountForVillager(target);
                        if (mount != null) {
                            mount.addPassenger(target);
                            player.sendMessage(Component.text(profiles.getFullName(target) + " mounted " + mount.getType().name() + "!", NamedTextColor.GREEN));
                        } else {
                            player.sendMessage(Component.text("No suitable saddled mount nearby!", NamedTextColor.RED));
                        }
                    }
                    player.closeInventory();
                }
                case 32 -> {
                    profiles.purchaseMedicalInsurance(player);
                    player.sendMessage(Component.text("You now have Medical Insurance! Nearby Clerics will heal you!", NamedTextColor.GREEN));
                    openInteractMenu(player, target);
                }
                case 33 -> {
                    if (target instanceof Villager) {
                        cycleCustomRole(target);
                        openInteractMenu(player, target);
                    }
                }
                case 34 -> openEditorScreen(player, target, "general");
            }
            return;
        }

        if (session.kind() == MenuSession.Kind.EDITOR) {
            if (slot == 0) { openEditorScreen(player, target, "general"); return; }
            if (slot == 1) { return; } // Character tab greyed out
            if (slot == 2) { openEditorScreen(player, target, "personality"); return; }
            if (slot == 3) { openEditorScreen(player, target, "traits"); return; }
            if (slot == 4) { openEditorScreen(player, target, "misc"); return; }
            if (slot == 31) {
                profiles.updateDisplayName(target);
                player.closeInventory();
                return;
            }

            switch (session.page()) {
                case "general" -> {
                    if (slot == 10) {
                        target.getPersistentDataContainer().remove(plugin.key("first_name"));
                        profiles.ensureProfile(target);
                        profiles.updateDisplayName(target);
                        openEditorScreen(player, target, "general");
                    } else if (slot == 12 && !(target instanceof IronGolem)) {
                        if (target instanceof Ageable ageable) {
                            if (ageable.isAdult()) ageable.setBaby();
                            else ageable.setAdult();
                        } else if (target instanceof PiglinAbstract piglin) {
                            piglin.setBaby(piglin.isAdult());
                        }
                        openEditorScreen(player, target, "general");
                    } else if (slot == 14) {
                        profiles.addHearts(target, player, event.isRightClick() ? -10 : 10);
                        openEditorScreen(player, target, "general");
                    } else if (slot == 16) {
                        profiles.setMood(target, profiles.getMood(target) + (event.isRightClick() ? -5 : 5));
                        openEditorScreen(player, target, "general");
                    }
                }
                case "personality" -> {
                    if (slot == 13) {
                        profiles.cyclePersonality(target);
                        openEditorScreen(player, target, "personality");
                    }
                }
                case "traits" -> {
                    if (slot == 13) {
                        profiles.setDwarfism(target, !profiles.hasDwarfism(target));
                        openEditorScreen(player, target, "traits");
                    }
                }
                case "misc" -> {
                    if (target instanceof Villager villager) {
                        if (slot == 11) {
                            cycleVillagerProfession(villager);
                            openEditorScreen(player, target, "misc");
                        } else if (slot == 13) {
                            cycleCustomRole(target);
                            openEditorScreen(player, target, "misc");
                        } else if (slot == 15) {
                            profiles.setOutlaw(target, !profiles.isOutlaw(target));
                            openEditorScreen(player, target, "misc");
                        }
                    }
                }
            }
        }
    }

    private void cycleCustomRole(LivingEntity target) {
        List<String> roles = List.of("NONE", "GUARD", "ARCHER", "FIREFIGHTER", "OUTLAW");
        int idx = roles.indexOf(profiles.getCustomRole(target));
        profiles.setCustomRole(target, roles.get((idx + 1) % roles.size()));
    }

    private void cycleVillagerProfession(Villager villager) {
        List<Villager.Profession> all = new ArrayList<>();
        Registry.VILLAGER_PROFESSION.forEach(all::add);
        int idx = all.indexOf(villager.getProfession());
        Villager.Profession next = all.get((idx + 1) % all.size());
        villager.setProfession(next);
        if (next != Villager.Profession.NONE && next != Villager.Profession.NITWIT && villager.getVillagerExperience() <= 0) {
            villager.setVillagerExperience(1);
        }
    }

    private Entity pickMountForVillager(LivingEntity villager) {
        boolean small = profiles.isSmallRider(villager);
        if (small) {
            Entity chicken = villager.getWorld().getNearbyEntities(villager.getLocation(), 12, 8, 12).stream()
                    .filter(e -> e instanceof Chicken && jockeyListener.isSaddledMount(e) && e.getPassengers().size() < 2)
                    .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(villager.getLocation())))
                    .orElse(null);
            if (chicken != null) return chicken;
        } else {
            Entity spider = villager.getWorld().getNearbyEntities(villager.getLocation(), 12, 8, 12).stream()
                    .filter(e -> e instanceof Spider && jockeyListener.isSaddledMount(e) && e.getPassengers().size() < 2)
                    .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(villager.getLocation())))
                    .orElse(null);
            if (spider != null) return spider;
        }
        return villager.getWorld().getNearbyEntities(villager.getLocation(), 10, 6, 10).stream()
                .filter(e -> e instanceof AbstractHorse h && h.getInventory().getSaddle() != null && e.getPassengers().size() < 2)
                .min(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(villager.getLocation())))
                .orElse(null);
    }

    private ItemStack button(Material mat, String title, List<String> loreLines) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(title, NamedTextColor.GOLD));
            meta.lore(loreLines.stream().map(line -> Component.text(line, NamedTextColor.GRAY)).toList());
            item.setItemMeta(meta);
        }
        return item;
    }
}
