package com.ancientkira.mcarem.server;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Zero-hard-dependency bridge for Geyser & Floodgate (Bedrock Edition players).
 */
public final class GeyserFloodgateBridge {
    private GeyserFloodgateBridge() {}

    /**
     * Returns true if the player is connected through Geyser or Floodgate.
     * Checks Floodgate API first, then Geyser API, then Floodgate's 0-MSB XUID UUID format.
     */
    public static boolean isBedrockPlayer(Player player) {
        if (player == null) return false;
        UUID uuid = player.getUniqueId();
        if (uuid.getMostSignificantBits() == 0L) {
            return true;
        }
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("floodgate")) {
                Class<?> apiClass = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
                Object api = apiClass.getMethod("getInstance").invoke(null);
                Method isFloodgate = apiClass.getMethod("isFloodgatePlayer", UUID.class);
                if (Boolean.TRUE.equals(isFloodgate.invoke(api, uuid))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            if (Bukkit.getPluginManager().isPluginEnabled("Geyser-Spigot")) {
                Class<?> geyserApiClass = Class.forName("org.geysermc.api.Geyser");
                Object api = geyserApiClass.getMethod("api").invoke(null);
                Method isBedrock = api.getClass().getMethod("isBedrockPlayer", UUID.class);
                if (Boolean.TRUE.equals(isBedrock.invoke(api, uuid))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
