package com.ancientkira.mca.network.c2s;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.network.HandleablePayload;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

public record InteractionCloseRequest(UUID villagerUUID) implements HandleablePayload {
    public static final CustomPacketPayload.Type<InteractionCloseRequest> TYPE = new CustomPacketPayload.Type<>(MCA.locate("interaction_close_request"));
    public static final StreamCodec<FriendlyByteBuf, InteractionCloseRequest> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, InteractionCloseRequest::villagerUUID,
            InteractionCloseRequest::new
    );

    @Override
    public void handleServer(ServerPlayer player) {
        if (player.level().getEntity(villagerUUID) instanceof net.minecraft.world.entity.Mob mob) {
            com.ancientkira.mca.server.NativeSocial.close(player, mob);
        }
        Entity v = com.ancientkira.mca.server.NativeSocial.resolve(player,villagerUUID);
        if(v instanceof VillagerEntityMCA profile) com.ancientkira.mca.server.NativeSocial.persist(player,profile);
        if (v instanceof VillagerEntityMCA villager && villager.getInteractions().getInteractingPlayer().orElse(null) == player) {
            // The old dialogue can be removed while a family tree or another screen opens.
            villager.getInteractions().stopInteracting(false);
        }
    }

    @Override
    public CustomPacketPayload.Type<InteractionCloseRequest> type() {
        return TYPE;
    }
}
