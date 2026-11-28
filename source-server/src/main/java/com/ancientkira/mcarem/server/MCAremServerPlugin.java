package com.ancientkira.mcarem.server;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class MCAremServerPlugin extends JavaPlugin {
    public static final String MOD_NAME = "MCA Lite";

    private VillagerProfileManager profileManager;
    private ItemAndRecipeManager itemManager;
    private GiftAndDialogueEngine dialogueEngine;
    private ChoreAndDefenseManager choreManager;
    private JockeyAndConversionListener jockeyListener;
    private InteractionMenuListener interactionListener;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.profileManager = new VillagerProfileManager(this);
        this.itemManager = new ItemAndRecipeManager(this, profileManager);
        this.dialogueEngine = new GiftAndDialogueEngine(this, profileManager, itemManager);
        this.choreManager = new ChoreAndDefenseManager(this, profileManager);
        this.jockeyListener = new JockeyAndConversionListener(this, profileManager);
        this.interactionListener = new InteractionMenuListener(
                this, profileManager, itemManager, dialogueEngine, jockeyListener
        );

        itemManager.registerRecipes();

        Bukkit.getPluginManager().registerEvents(itemManager, this);
        Bukkit.getPluginManager().registerEvents(jockeyListener, this);
        Bukkit.getPluginManager().registerEvents(interactionListener, this);

        MCAremCommand commandHandler = new MCAremCommand(this, profileManager, itemManager, interactionListener);
        PluginCommand mcaCommand = getCommand("mca");
        if (mcaCommand != null) {
            mcaCommand.setExecutor(commandHandler);
            mcaCommand.setTabCompleter(commandHandler);
        }

        // Tick following/staying villagers, outlaw pardons, chores, baby items, and ridden jockey mounts
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            profileManager.tickServer();
            choreManager.tick();
            jockeyListener.tickMounts();
        }, 1L, 1L);

        Bukkit.getScheduler().runTaskTimer(this, () -> itemManager.tickBabyItems(), 20L, 20L);

        getLogger().info(MOD_NAME + " enabled! Server-only Paper port of MCArem with full core MCA features is active.");
    }

    @Override
    public void onDisable() {
        if (profileManager != null) {
            profileManager.saveAll();
        }
        getLogger().info(MOD_NAME + " disabled.");
    }

    public NamespacedKey key(String path) {
        return new NamespacedKey(this, path);
    }

    public VillagerProfileManager getProfileManager() {
        return profileManager;
    }

    public ItemAndRecipeManager getItemManager() {
        return itemManager;
    }

    public GiftAndDialogueEngine getDialogueEngine() {
        return dialogueEngine;
    }

    public ChoreAndDefenseManager getChoreManager() {
        return choreManager;
    }

    public JockeyAndConversionListener getJockeyListener() {
        return jockeyListener;
    }

    public InteractionMenuListener getInteractionListener() {
        return interactionListener;
    }
}
