package com.ancientkira.mca.fabric;

import com.ancientkira.mca.ClientProxyAbstractImpl;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.KeyBindings;
import com.ancientkira.mca.MCAClient;
import com.ancientkira.mca.block.BlockEntityTypesMCA;
import com.ancientkira.mca.client.gui.MCAScreens;
import com.ancientkira.mca.client.particle.InteractionParticle;
import com.ancientkira.mca.client.render.*;
import com.ancientkira.mca.client.resources.ColorPaletteLoader;
import com.ancientkira.mca.client.resources.GeneratedEyeTextureReloadListener;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.registry.EntitiesMCA;
import com.ancientkira.mca.registry.ParticleTypesMCA;
import com.ancientkira.mca.resources.ApiReloadListener;
import com.ancientkira.mca.resources.FaceList;
import com.ancientkira.mca.resources.Supporters;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleProviderRegistry;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.entity.EntityRenderers;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.ZombieVillagerRenderer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.entity.player.Player;

public final class MCAFabricClient extends ClientProxyAbstractImpl implements ClientModInitializer {
    private static void registerReloadListener(ResourceLoader loader, net.minecraft.resources.Identifier id, PreparableReloadListener listener) {
        loader.registerReloadListener(id, listener);
    }

    @Override
    public void onInitializeClient() {
        Network.registerClientSender(new Network.ClientSender() {
            @Override
            public void sendToServer(com.ancientkira.mca.network.HandleablePayload payload) {
                ClientPlayNetworking.send(payload);
            }

            @Override
            public boolean canSend(net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<?> type) {
                return ClientPlayNetworking.canSend(type);
            }
        });

        if (Config.getInstance().useSquidwardModels) {
            EntityRenderers.register(EntitiesMCA.PERSON, VillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.SICKENED_PERSON, ZombieVillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.SICKENED_VILLAGER, ZombieVillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.MALE_VILLAGER, VillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.FEMALE_VILLAGER, VillagerRenderer::new);

            EntityRenderers.register(EntitiesMCA.ZOMBIE_PERSON, ZombieVillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.MALE_ZOMBIE_VILLAGER, ZombieVillagerRenderer::new);
            EntityRenderers.register(EntitiesMCA.FEMALE_ZOMBIE_VILLAGER, ZombieVillagerRenderer::new);
        } else {
            EntityRenderers.register(EntitiesMCA.PERSON, VillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.SICKENED_PERSON, ZombieVillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.SICKENED_VILLAGER, ZombieVillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.MALE_VILLAGER, VillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.FEMALE_VILLAGER, VillagerEntityMCARenderer::new);

            EntityRenderers.register(EntitiesMCA.ZOMBIE_PERSON, ZombieVillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.MALE_ZOMBIE_VILLAGER, ZombieVillagerEntityMCARenderer::new);
            EntityRenderers.register(EntitiesMCA.FEMALE_ZOMBIE_VILLAGER, ZombieVillagerEntityMCARenderer::new);
        }

        EntityRenderers.register(EntitiesMCA.GRIM_REAPER, GrimReaperRenderer::new);
        EntityRenderers.register(EntitiesMCA.VILLAGER_FISHING_HOOK, com.ancientkira.mca.client.render.VillagerFishingHookRenderer::new);
        EntityRenderers.register(EntitiesMCA.CRIB, CribEntityRenderer::new);
        EntityRenderers.register(EntitiesMCA.GOLEM, GolemEntityMCARenderer::new);
        EntityRenderers.register(EntitiesMCA.RAIDER_GOLEM, GolemEntityMCARenderer::new);

        ParticleProviderRegistry.getInstance().register(ParticleTypesMCA.NEG_INTERACTION, InteractionParticle.Factory::new);
        ParticleProviderRegistry.getInstance().register(ParticleTypesMCA.POS_INTERACTION, InteractionParticle.Factory::new);

        BlockEntityRenderers.register(BlockEntityTypesMCA.CORPSE, com.ancientkira.mca.client.render.CorpseBlockEntityRenderer::new);
        BlockEntityRenderers.register(BlockEntityTypesMCA.TOMBSTONE, TombstoneBlockEntityRenderer::new);

        // Register resource reload listeners
        ResourceLoader resourceLoader = ResourceLoader.get(PackType.CLIENT_RESOURCES);
        registerReloadListener(resourceLoader, MCAScreens.ID, new MCAScreens());
        registerReloadListener(resourceLoader, ColorPaletteLoader.ID, new ColorPaletteLoader());
        registerReloadListener(resourceLoader, Supporters.ID, new Supporters());
        registerReloadListener(resourceLoader, ApiReloadListener.ID, new ApiReloadListener());
        registerReloadListener(resourceLoader, FaceList.ID, new FaceList());
        registerReloadListener(resourceLoader, GeneratedEyeTextureReloadListener.ID, GeneratedEyeTextureReloadListener.INSTANCE);

        ClientPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                MCAClient.onLogin()
        );

        ClientTickEvents.START_CLIENT_TICK.register(MCAClient::tickClient);

        KeyBindings.list.forEach(KeyMappingHelper::registerKeyMapping);
    }

    @Override
    public Player getClientPlayer() {
        return Minecraft.getInstance().player;
    }
}
