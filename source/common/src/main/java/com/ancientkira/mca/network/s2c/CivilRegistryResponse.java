package com.ancientkira.mca.network.s2c;

import com.ancientkira.mca.ClientProxy;
import com.ancientkira.mca.MCA;
import com.ancientkira.mca.network.HandleablePayload;
import com.ancientkira.mca.server.world.data.CivilRegistryManager;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.Optional;

public record CivilRegistryResponse(int index, int snapshotSize, Optional<JournalId> journal, List<Component> lines) implements HandleablePayload {
    public record JournalId(Identifier dimension, int village) {
        public static final StreamCodec<ByteBuf, JournalId> STREAM_CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, JournalId::dimension, ByteBufCodecs.INT, JournalId::village, JournalId::new);
    }

    public static final CustomPacketPayload.Type<CivilRegistryResponse> TYPE = new Type<>(MCA.locate("civil_registry_response_v3"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CivilRegistryResponse> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, CivilRegistryResponse::index,
            ByteBufCodecs.INT, CivilRegistryResponse::snapshotSize,
            ByteBufCodecs.optional(JournalId.STREAM_CODEC), CivilRegistryResponse::journal,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(CivilRegistryManager.PAGE_ENTRIES)),
            CivilRegistryResponse::lines, CivilRegistryResponse::new);

    @Override
    public void handle(Player player) {
        ClientProxy.getNetworkHandler().handleCivilRegistryResponse(this);
    }

    @Override
    public CustomPacketPayload.Type<CivilRegistryResponse> type() {
        return TYPE;
    }
}
