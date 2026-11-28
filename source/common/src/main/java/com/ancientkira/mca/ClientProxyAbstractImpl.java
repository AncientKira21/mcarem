package com.ancientkira.mca;

import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.PlayerDimensions;
import com.ancientkira.mca.network.ClientHandler;
import com.ancientkira.mca.network.ClientHandlerImpl;

import java.util.Optional;
import java.util.UUID;

public abstract class ClientProxyAbstractImpl extends ClientProxy.Impl {
    private ClientHandler networkHandler;

    @Override
    public final void playVillagerGreeting(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        com.ancientkira.mca.client.tts.SpeechManager.INSTANCE.playGreeting(villager);
    }

    @Override
    public final void playVillagerWelcomeEmote(int entityId, boolean relative) {
        com.ancientkira.mca.compat.PunchyMovesCompat.triggerGreetingEmote(entityId, relative);
    }

    @Override
    public final void playVillagerHurt(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        com.ancientkira.mca.client.tts.SpeechManager.INSTANCE.playHurt(villager);
    }

    @Override
    public final void playPlayerHurt(UUID uuid, net.minecraft.world.entity.player.Player player) {
        if (!Config.getInstance().useMCAVoices && !Config.getInstance().enableOnlineTTS) return;
        MCAClient.getPlayerData(uuid).ifPresent(data -> {
            data.asEntity().setPos(player.getX(), player.getY(), player.getZ());
            com.ancientkira.mca.client.tts.SpeechManager.INSTANCE.playHurt(data);
        });
    }

    @Override
    public final void playVillagerScream(com.ancientkira.mca.entity.VillagerLike<?> villager) {
        com.ancientkira.mca.client.tts.SpeechManager.INSTANCE.playScream(villager);
    }

    @Override
    public final synchronized ClientHandler getNetworkHandler() {
        if (networkHandler == null) {
            networkHandler = new ClientHandlerImpl();
        }
        return networkHandler;
    }

    @Override
    public final Optional<PlayerDimensions.Scale> getPlayerCollisionScale(UUID uuid) {
        return MCAClient.getPlayerCollisionScale(uuid);
    }

    @Override
    public final Optional<VillagerLike<?>> getPlayerData(UUID uuid) {
        return MCAClient.getPlayerData(uuid);
    }
}
