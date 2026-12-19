package com.ancientkira.mca;

import com.ancientkira.mca.client.gui.SkinLibraryScreen;
import com.ancientkira.mca.client.resources.ClientSkinCatalog;
import com.ancientkira.mca.client.tts.SpeechManager;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.PlayerDimensions;
import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.c2s.ConfigRequest;
import com.ancientkira.mca.network.c2s.PlayerDataRequest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.*;

public class MCAClient {
    public static final Map<UUID, VillagerLike<?>> playerData = new HashMap<>();
    private static final Map<UUID, PlayerDimensions.Scale> playerCollisionScales = new HashMap<>();
    public static final Set<UUID> playerDataRequests = new HashSet<>();
    private static final DestinyManager destinyManager = new DestinyManager();
    private static boolean checkedLocalConfig;

    public static DestinyManager getDestinyManager() {
        return destinyManager;
    }

    public static void onLogin() {
        playerData.clear();
        playerCollisionScales.clear();
        playerDataRequests.clear();
        ClientSkinCatalog.clear();
        Network.sendToServer(new ConfigRequest());
        ClientSkinCatalog.sync();
    }

    public static void onLogout() {
        playerData.clear();
        playerCollisionScales.clear();
        playerDataRequests.clear();
        ClientSkinCatalog.clear();
        com.ancientkira.mca.client.gui.immersive_library.SkinCache.clearSessionTextures();
        com.ancientkira.mca.client.render.DynamicSkinCache.clear();
    }

    public static Optional<VillagerLike<?>> getPlayerData(UUID uuid) {
        if (!isPlayerRendererAllowed() && !needsPlayerDataForDimensions()) {
            return Optional.empty();
        }

        if (!playerDataRequests.contains(uuid) && Minecraft.getInstance().getConnection() != null) {
            playerDataRequests.add(uuid);
            Network.sendToServer(new PlayerDataRequest(uuid));
        }
        return Optional.ofNullable(playerData.get(uuid));
    }

    public static boolean useExpandedPersonalityTranslations() {
        boolean isTTSPackActive = Minecraft.getInstance().getResourceManager().listPacks().anyMatch(pack -> {
            return pack.packId().contains("MCAVoices");
        });
        return !isTTSPackActive && Minecraft.getInstance().options.languageCode.equals("en_us") && !Config.getInstance().enableOnlineTTS;
    }

    public static boolean useGeneticsRenderer(UUID uuid) {
        return isPlayerRendererAllowed() && getGeneticsRendererData(uuid).isPresent();
    }

    public static boolean useVillagerRenderer(UUID uuid) {
        return isPlayerRendererAllowed() && getVillagerRendererData(uuid).isPresent();
    }

    public static Optional<VillagerLike<?>> getGeneticsRendererData(UUID uuid) {
        return getPlayerData(uuid).filter(data -> data.getPlayerModel() != VillagerLike.PlayerModel.VANILLA);
    }

    public static Optional<VillagerLike<?>> getVillagerRendererData(UUID uuid) {
        return getPlayerData(uuid).filter(data -> data.getPlayerModel() == VillagerLike.PlayerModel.VILLAGER);
    }

    public static boolean renderArms(UUID uuid, String key) {
        return useVillagerRenderer(uuid) &&
               Config.getInstance().playerRendererBlacklist.entrySet().stream()
                       .filter(entry -> entry.getValue().equals("arms") || entry.getValue().equals(key))
                       .noneMatch(entry -> MCA.platformHelper.isModLoaded(entry.getKey()));
    }

    public static void tickClient(Minecraft client) {
        com.ancientkira.mca.client.CollisionVisibilityRepairClient.tick(client);
        com.ancientkira.mca.client.DiscCordPlaybackMonitor.tick(client);
        destinyManager.tick(client);

        if (KeyBindings.SKIN_LIBRARY.consumeClick()) {
            Minecraft.getInstance().setScreen(new SkinLibraryScreen());
        }

        SpeechManager.INSTANCE.tick(client);
    }

    private static void showLocalConfigWarning(Minecraft client) {
        if (checkedLocalConfig || !client.isGameLoadFinished()) {
            return;
        }

        checkedLocalConfig = true;
        if (Config.getInstance().isUsingTemporaryDefaults()) {
            SystemToast.add(client.getToastManager(), new SystemToast.SystemToastId(10_000L),
                    Component.translatable("mca.config.unreadable.title"),
                    Component.translatable("mca.config.unreadable.message"));
        }
    }

    public static Optional<PlayerDimensions.Scale> getPlayerCollisionScale(UUID uuid) {
        return getPlayerData(uuid).map(ignored -> playerCollisionScales.get(uuid));
    }

    public static void addPlayerData(UUID uuid, VillagerEntityMCA villager, PlayerDimensions.Scale collisionScale) {
        playerData.put(uuid, villager);
        playerCollisionScales.put(uuid, collisionScale);

        Minecraft client = Minecraft.getInstance();
        if (client.level != null) {
            Player player = client.level.getPlayerByUUID(uuid);
            if (player != null) {
                player.refreshDimensions();
            }
        }
    }

    public static void refreshPlayerDataDependentDimensions() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return;
        }

        for (Player player : client.level.players()) {
            if (needsPlayerDataForDimensions()) {
                getPlayerData(player.getUUID());
            }
            player.refreshDimensions();
        }
    }

    private static boolean needsPlayerDataForDimensions() {
        return Config.getServerConfig().scalePlayerHitboxWithSizeAndWidth
                || Config.getInstance().scaleEyeHeightWithPlayerHeight;
    }

    public static boolean isPlayerRendererAllowed() {
        return Config.getInstance().enableVillagerPlayerModel &&
               Config.getInstance().playerRendererBlacklist.entrySet().stream()
                       .filter(entry -> entry.getValue().equals("all") || entry.getValue().equals("block_player"))
                       .noneMatch(entry -> MCA.platformHelper.isModLoaded(entry.getKey()));
    }

    public static boolean isVillagerRendererAllowed() {
        return !Config.getInstance().forceVillagerPlayerModel &&
               Config.getInstance().playerRendererBlacklist.entrySet().stream()
                       .filter(entry -> entry.getValue().equals("all") || entry.getValue().equals("block_villager"))
                       .noneMatch(entry -> MCA.platformHelper.isModLoaded(entry.getKey()));
    }

    public static boolean areShadersAllowed(String key) {
        return Config.getInstance().enablePlayerShaders &&
               Config.getInstance().playerRendererBlacklist.entrySet().stream()
                       .filter(entry -> entry.getValue().equals("shaders") || entry.getValue().equals(key))
                       .noneMatch(entry -> MCA.platformHelper.isModLoaded(entry.getKey()));
    }

    public static boolean areShadersAllowed() {
        return areShadersAllowed("shaders");
    }
}
