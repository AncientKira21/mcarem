package com.ancientkira.mcarem.server;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.StructureType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class GiftAndDialogueEngine {
    private static final Map<Material, Integer> GIFT_VALUES = Map.ofEntries(
            Map.entry(Material.DIAMOND, 25),
            Map.entry(Material.NETHERITE_INGOT, 40),
            Map.entry(Material.EMERALD, 15),
            Map.entry(Material.GOLDEN_APPLE, 20),
            Map.entry(Material.CAKE, 18),
            Map.entry(Material.COOKIE, 8),
            Map.entry(Material.BREAD, 6),
            Map.entry(Material.APPLE, 6),
            Map.entry(Material.POPPY, 10),
            Map.entry(Material.DANDELION, 8),
            Map.entry(Material.BLUE_ORCHID, 12),
            Map.entry(Material.ALLIUM, 12),
            Map.entry(Material.GOLD_INGOT, 12),
            Map.entry(Material.IRON_INGOT, 8),
            Map.entry(Material.COOKED_BEEF, 10),
            Map.entry(Material.PUMPKIN_PIE, 12),
            Map.entry(Material.ROTTEN_FLESH, -15),
            Map.entry(Material.POISONOUS_POTATO, -15),
            Map.entry(Material.DIRT, -10)
    );

    private final MCAremServerPlugin plugin;
    private final VillagerProfileManager profiles;
    private final ItemAndRecipeManager items;
    private final Random random = new Random();

    public GiftAndDialogueEngine(MCAremServerPlugin plugin, VillagerProfileManager profiles, ItemAndRecipeManager items) {
        this.plugin = plugin;
        this.profiles = profiles;
        this.items = items;
    }

    public void performSocialInteraction(Player player, LivingEntity target, String action) {
        profiles.ensureProfile(target);
        int currentHearts = profiles.getHearts(target, player);
        int mood = profiles.getMood(target);
        String personality = profiles.getPersonality(target);

        int baseChance = switch (action) {
            case "CHAT" -> 75;
            case "JOKE" -> 65 + ("Witty".equals(personality) ? 20 : 0);
            case "SHAKE_HANDS" -> 80 + ("Friendly".equals(personality) ? 15 : 0);
            case "TELL_STORY" -> 60 + (currentHearts / 4);
            case "FLIRT" -> 45 + (currentHearts / 2) + ("Confident".equals(personality) ? 15 : 0);
            case "HUG" -> 50 + (currentHearts / 2) + ("Gentle".equals(personality) ? 20 : 0);
            case "KISS" -> 25 + currentHearts;
            default -> 70;
        };

        int baseReward = switch (action) {
            case "CHAT" -> 4;
            case "JOKE" -> 6;
            case "SHAKE_HANDS" -> 4;
            case "TELL_STORY" -> 7;
            case "FLIRT" -> 8;
            case "HUG" -> 9;
            case "KISS" -> 12;
            default -> 5;
        };

        boolean success = random.nextInt(100) < Math.clamp(baseChance + mood, 15, 95);
        int delta = success ? baseReward : -Math.max(2, baseReward / 2);
        if (!success && "Sensitive".equals(personality)) {
            delta *= 2;
        }

        profiles.addHearts(target, player, delta);
        profiles.setMood(target, mood + (success ? 1 : -1));

        if (success) {
            target.getWorld().spawnParticle(Particle.HEART, target.getEyeLocation().add(0, 0.4, 0), 4, 0.25, 0.25, 0.25);
            player.sendMessage(Component.text(profiles.getFullName(target) + ": " + positiveLine(action), NamedTextColor.GREEN));
        } else {
            target.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, target.getEyeLocation().add(0, 0.4, 0), 4, 0.25, 0.25, 0.25);
            player.sendMessage(Component.text(profiles.getFullName(target) + ": " + negativeLine(action), NamedTextColor.RED));
        }
    }

    public void giveHeldGift(Player player, LivingEntity target) {
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) {
            player.sendMessage(Component.text("Hold an item in your main hand to gift it!", NamedTextColor.YELLOW));
            return;
        }

        String mcaId = items.getMcaItemId(held);
        if ("wedding_ring".equals(mcaId) || "engagement_ring".equals(mcaId)) {
            handleProposal(player, target, "engagement_ring".equals(mcaId), held);
            return;
        }
        if ("divorce_papers".equals(mcaId) || held.getType() == Material.PAPER && profiles.isMarriedTo(target, player.getUniqueId())) {
            handleDivorce(player, target, held);
            return;
        }
        if ("matchmakers_ring".equals(mcaId)) {
            handleMatchmaker(player, target, held);
            return;
        }

        int value = GIFT_VALUES.getOrDefault(held.getType(), 5);
        String favFood = profiles.getFavoriteFood(target);
        if (held.getType().name().equalsIgnoreCase(favFood)) {
            value += 12;
        }

        held.setAmount(held.getAmount() - 1);
        profiles.addHearts(target, player, value);
        profiles.addToSharedInventory(target, new ItemStack(held.getType(), 1));

        if (value > 0) {
            target.getWorld().spawnParticle(Particle.HEART, target.getEyeLocation().add(0, 0.4, 0), 6, 0.3, 0.3, 0.3);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_VILLAGER_YES, 0.8F, 1.0F);
            player.sendMessage(Component.text(profiles.getFullName(target)
                    + ": Thank you so much! (+" + value + " Hearts)", NamedTextColor.GOLD));
        } else {
            target.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, target.getEyeLocation().add(0, 0.4, 0), 6, 0.3, 0.3, 0.3);
            target.getWorld().playSound(target.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8F, 1.0F);
            player.sendMessage(Component.text(profiles.getFullName(target)
                    + ": Ugh, why would you give me this?! (" + value + " Hearts)", NamedTextColor.RED));
        }
    }

    private void handleProposal(Player player, LivingEntity target, boolean engagement, ItemStack ring) {
        if (profiles.getSpouseUuid(target).isPresent()) {
            player.sendMessage(Component.text(profiles.getFullName(target) + " is already married!", NamedTextColor.RED));
            return;
        }
        int required = engagement
                ? plugin.getConfig().getInt("engagement-hearts-requirement", 50)
                : plugin.getConfig().getInt("marriage-hearts-requirement", 100);
        int hearts = profiles.getHearts(target, player);
        if (hearts < required) {
            player.sendMessage(Component.text(profiles.getFullName(target)
                    + ": I don't know you well enough yet! (" + hearts + "/" + required + " Hearts)", NamedTextColor.RED));
            return;
        }
        ring.setAmount(ring.getAmount() - 1);
        profiles.marry(target, player);
        target.getWorld().spawnParticle(Particle.HEART, target.getEyeLocation().add(0, 0.5, 0), 15, 0.5, 0.5, 0.5);
        target.getWorld().playSound(target.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8F, 1.2F);
        player.sendMessage(Component.text("You are now married to " + profiles.getFullName(target) + "! Congratulations!", NamedTextColor.LIGHT_PURPLE));
    }

    private void handleDivorce(Player player, LivingEntity target, ItemStack papers) {
        if (!profiles.isMarriedTo(target, player.getUniqueId())) {
            player.sendMessage(Component.text("You are not married to " + profiles.getFullName(target) + "!", NamedTextColor.RED));
            return;
        }
        papers.setAmount(papers.getAmount() - 1);
        profiles.divorce(target, player);
        profiles.addHearts(target, player, -50);
        player.sendMessage(Component.text("You divorced " + profiles.getFullName(target) + ".", NamedTextColor.YELLOW));
    }

    private void handleMatchmaker(Player player, LivingEntity target, ItemStack ring) {
        Villager partner = target.getWorld().getNearbyEntities(target.getLocation(), 8, 4, 8).stream()
                .filter(e -> e instanceof Villager && !e.equals(target))
                .map(Villager.class::cast)
                .filter(v -> profiles.getSpouseUuid(v).isEmpty())
                .findFirst().orElse(null);
        if (partner == null) {
            player.sendMessage(Component.text("Bring another unmarried villager within 8 blocks to matchmake!", NamedTextColor.YELLOW));
            return;
        }
        ring.setAmount(ring.getAmount() - 1);
        profiles.marryVillagers(target, partner);
        target.getWorld().spawnParticle(Particle.HEART, target.getEyeLocation(), 12, 0.4, 0.4, 0.4);
        partner.getWorld().spawnParticle(Particle.HEART, partner.getEyeLocation(), 12, 0.4, 0.4, 0.4);
        player.sendMessage(Component.text(profiles.getFullName(target) + " and " + profiles.getFullName(partner) + " are now married!", NamedTextColor.LIGHT_PURPLE));
    }

    public void procreate(Player player, LivingEntity spouse) {
        if (!profiles.isMarriedTo(spouse, player.getUniqueId())) {
            player.sendMessage(Component.text("You must be married to " + profiles.getFullName(spouse) + " to procreate!", NamedTextColor.RED));
            return;
        }
        if (profiles.getHearts(spouse, player) < 100) {
            player.sendMessage(Component.text("You need at least 100 Hearts with your spouse to procreate!", NamedTextColor.RED));
            return;
        }
        boolean boy = random.nextBoolean();
        String childName = profiles.pickRandomFirstName();
        ItemStack baby = items.createBabyItem(boy, childName, player.getUniqueId(), spouse.getUniqueId());
        player.getInventory().addItem(baby);
        spouse.getWorld().spawnParticle(Particle.HEART, spouse.getEyeLocation().add(0, 0.5, 0), 20, 0.4, 0.4, 0.4);
        player.sendMessage(Component.text("A baby (" + childName + ") has been born! Keep the baby in your inventory to help them grow!", NamedTextColor.LIGHT_PURPLE));
    }

    private String positiveLine(String action) {
        return switch (action) {
            case "CHAT" -> "It's always wonderful talking with you!";
            case "JOKE" -> "Hahaha! That's the funniest thing I've heard all day!";
            case "SHAKE_HANDS" -> "Pleasure to meet you, friend!";
            case "TELL_STORY" -> "What an incredible adventure!";
            case "FLIRT" -> "Oh my, you're making me blush!";
            case "HUG" -> "Aww, I really needed that hug!";
            case "KISS" -> "You mean the world to me!";
            default -> "That made my day!";
        };
    }

    private String negativeLine(String action) {
        return switch (action) {
            case "JOKE" -> "That wasn't funny at all...";
            case "FLIRT" -> "Please keep your distance!";
            case "HUG" -> "Don't touch me right now!";
            case "KISS" -> "Whoa! Way too soon for that!";
            default -> "I'm not in the mood for that.";
        };
    }
}
