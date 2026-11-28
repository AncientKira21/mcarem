package com.ancientkira.mca;

import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.PlayerDimensions;
import com.ancientkira.mca.network.ClientHandler;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

public class ClientProxy {
    private static Impl INSTANCE = new Impl();

    @Nullable
    public static Player getClientPlayer() {
        return INSTANCE.getClientPlayer();
    }

    public static ClientHandler getNetworkHandler() {
        return INSTANCE.getNetworkHandler();
    }

    public static Optional<VillagerLike<?>> getPlayerData(UUID uuid) {
        return INSTANCE.getPlayerData(uuid);
    }

    public static Optional<PlayerDimensions.Scale> getPlayerCollisionScale(UUID uuid) {
        return INSTANCE.getPlayerCollisionScale(uuid);
    }

    public static void playVillagerGreeting(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        INSTANCE.playVillagerGreeting(villager);
    }

    public static void playVillagerWelcomeEmote(int entityId, boolean relative) {
        INSTANCE.playVillagerWelcomeEmote(entityId, relative);
    }

    public static void playVillagerHurt(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        INSTANCE.playVillagerHurt(villager);
    }

    public static void playPlayerHurt(UUID uuid, Player player) {
        INSTANCE.playPlayerHurt(uuid, player);
    }

    public static void playVillagerScream(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        INSTANCE.playVillagerScream(villager);
    }

    public static class Impl {
        protected Impl() {
            INSTANCE = this;
        }

        public void playVillagerScream(com.ancientkira.mca.entity.VillagerLike<?> villager) { }

        public void playVillagerHurt(com.ancientkira.mca.entity.VillagerLike<?> villager) { }

        public void playPlayerHurt(UUID uuid, Player player) { }

        public void playVillagerGreeting(com.ancientkira.mca.entity.VillagerLike<?> villager) { }

        public void playVillagerWelcomeEmote(int entityId, boolean relative) { }

        public Player getClientPlayer() {
            return null;
        }

        public ClientHandler getNetworkHandler() {
            return null;
        }

        public Optional<PlayerDimensions.Scale> getPlayerCollisionScale(UUID uuid) {
            return Optional.empty();
        }

        public Optional<VillagerLike<?>> getPlayerData(UUID uuid) {
            return Optional.empty();
        }
    }
}
