package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.List;

public final class MCAremCommand implements CommandExecutor, TabCompleter {
    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;
    private final ItemAndRecipeManager items;
    private final InteractionMenuListener menus;

    public MCAremCommand(
            MCAremServerPlugin plugin,
            VillagerProfileManager profiles,
            ItemAndRecipeManager items,
            InteractionMenuListener menus
    ) {
        this.plugin = plugin;
        this.profiles = profiles;
        this.items = items;
        this.menus = menus;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("MCA Lite commands require a player.", NamedTextColor.RED));
            return true;
        }
        String sub = args.length == 0 ? "blueprint" : args[0].toLowerCase();
        switch (sub) {
            case "blueprint" -> menus.openBlueprintHub(player);
            case "policy", "policies" -> menus.openPoliciesScreen(player);
            case "whistle" -> menus.openWhistleMenu(player);
            case "tracker" -> menus.openTrackerMenu(player);
            case "interact" -> {
                Entity target = player.getTargetEntity(8);
                if (target instanceof LivingEntity living && profiles.isSupportedSocialEntity(living)) {
                    menus.openInteractMenu(player, living);
                } else {
                    player.sendMessage(Component.text("Look at a Villager, Piglin, or Iron Golem within 8 blocks!", NamedTextColor.RED));
                }
            }
            case "editor" -> {
                Entity target = player.getTargetEntity(8);
                if (target instanceof LivingEntity living && profiles.isSupportedSocialEntity(living)) {
                    menus.openEditorScreen(player, living, "general");
                } else {
                    player.sendMessage(Component.text("Look at a Villager, Piglin, or Iron Golem within 8 blocks!", NamedTextColor.RED));
                }
            }
            case "items" -> {
                if (!player.isOp() && !player.hasPermission("mcalite.cheats")) {
                    player.sendMessage(Component.text("Requires OP or mcalite.cheats!", NamedTextColor.RED));
                    return true;
                }
                player.getInventory().addItem(
                        items.createMcaItem("villager_editor", Material.WRITABLE_BOOK, "Villager Editor", NamedTextColor.GOLD, List.of("Right-click a villager to edit!")),
                        items.createMcaItem("blueprint", Material.FILLED_MAP, "Village Blueprint", NamedTextColor.AQUA, List.of("Right-click to open Blueprint!")),
                        items.createMcaItem("whistle", Material.GOAT_HORN, "Villager Whistle", NamedTextColor.YELLOW, List.of("Right-click to summon villagers!")),
                        items.createMcaItem("villager_tracker", Material.RECOVERY_COMPASS, "Villager Tracker", NamedTextColor.GREEN, List.of("Right-click to track villagers!")),
                        items.createMcaItem("wedding_ring", Material.GOLD_NUGGET, "Wedding Ring", NamedTextColor.GOLD, List.of("Right-click a villager at 100+ Hearts!")),
                        items.createMcaItem("engagement_ring", Material.SUNFLOWER, "Engagement Ring", NamedTextColor.GREEN, List.of("Right-click a villager at 50+ Hearts!")),
                        items.createMcaItem("matchmakers_ring", Material.POPPY, "Matchmaker's Ring", NamedTextColor.LIGHT_PURPLE, List.of("Right-click to marry two nearby villagers!")),
                        items.createMcaItem("divorce_papers", Material.PAPER, "Divorce Papers", NamedTextColor.RED, List.of("Right-click your spouse to divorce!")),
                        items.createMcaItem("staff_of_life", Material.END_ROD, "Staff of Life", NamedTextColor.LIGHT_PURPLE, List.of("Right-click a grave or open Revival GUI!")),
                        items.createMcaItem("scythe", Material.NETHERITE_HOE, "Grim Reaper's Scythe", NamedTextColor.DARK_PURPLE, List.of("Shift+Right-click ground to summon Grim Reaper!"))
                );
                player.sendMessage(Component.text("Granted all MCA Lite items!", NamedTextColor.GREEN));
            }
            case "revive" -> {
                if (args.length < 2) {
                    menus.openReviverMenu(player);
                    return true;
                }
                String query = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                if (profiles.reviveVillager(player, query, player.getLocation())) {
                    player.sendMessage(Component.text("Revived " + query + " and cleaned up their natural grave corpse!", NamedTextColor.GREEN));
                } else {
                    player.sendMessage(Component.text("No deceased villager found matching '" + query + "'.", NamedTextColor.RED));
                }
            }
            case "rank" -> {
                if (!player.isOp() && !player.hasPermission("mcalite.cheats")) {
                    player.sendMessage(Component.text("Requires OP or mcalite.cheats!", NamedTextColor.RED));
                    return true;
                }
                int rank = args.length >= 2 ? Integer.parseInt(args[1]) : 3;
                profiles.setPlayerRank(player, rank);
                player.sendMessage(Component.text("Your village rank is now " + profiles.getPlayerRankTitle(player) + " (" + rank + ").", NamedTextColor.GREEN));
            }
            case "reload" -> {
                plugin.reloadConfig();
                player.sendMessage(Component.text(MCAremServerPlugin.MOD_NAME + " configuration reloaded!", NamedTextColor.GREEN));
            }
            default -> menus.openBlueprintHub(player);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("blueprint", "policies", "whistle", "tracker", "interact", "editor", "items", "revive", "rank", "reload");
        }
        return List.of();
    }
}
