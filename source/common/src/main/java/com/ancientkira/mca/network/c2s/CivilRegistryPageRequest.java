package com.ancientkira.mca.network.c2s;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.network.HandleablePayload;
import com.ancientkira.mca.network.Network;
import com.ancientkira.mca.network.s2c.CivilRegistryResponse;
import com.ancientkira.mca.network.s2c.CivilRegistryResponse.JournalId;
import com.ancientkira.mca.server.world.data.CivilRegistryManager;
import com.ancientkira.mca.server.world.data.PlayerSaveData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;

/** from counts source entries consumed; snapshotSize excludes entries prepended since this book opened. */
public record CivilRegistryPageRequest(int index, int from, int snapshotSize, Optional<JournalId> journal) implements HandleablePayload {
    public static final CustomPacketPayload.Type<CivilRegistryPageRequest> TYPE = new Type<>(MCA.locate("civil_registry_page_request_v3"));
    public static final StreamCodec<FriendlyByteBuf, CivilRegistryPageRequest> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, CivilRegistryPageRequest::index,
            ByteBufCodecs.INT, CivilRegistryPageRequest::from,
            ByteBufCodecs.INT, CivilRegistryPageRequest::snapshotSize,
            ByteBufCodecs.optional(JournalId.STREAM_CODEC), CivilRegistryPageRequest::journal,
            CivilRegistryPageRequest::new);

    public CivilRegistryResponse read(JournalId source, CivilRegistryManager entries) {
        int size = entries.entryCount();
        int snapshot = snapshotSize == -1 && from == 0 ? size : snapshotSize;
        if (from < 0 || snapshot < 0 || snapshot > size || from > snapshot) {
            return new CivilRegistryResponse(index, 0, Optional.of(source), List.of());
        }
        int start = size - snapshot + from;
        return new CivilRegistryResponse(index, snapshot, Optional.of(source), entries.getPage(start, size));
    }

    @Override
    public void handleServer(ServerPlayer player) {
        var level = player.level();
        boolean opening = from == 0 && snapshotSize == -1 && journal.isEmpty();
        var result = PlayerSaveData.get(player).getRegistryVillage(level).flatMap(village -> {
            var current = new JournalId(level.dimension().identifier(), village.getId());
            if (!opening && (snapshotSize < 0 || from < 0 || from > snapshotSize || journal.filter(current::equals).isEmpty())) {
                return Optional.empty();
            }
            return village.getCivilRegistry().map(entries -> read(current, entries));
        }).orElseGet(() -> new CivilRegistryResponse(index, 0, Optional.empty(), List.of()));
        Network.sendToPlayer(result, player);
    }

    @Override
    public CustomPacketPayload.Type<CivilRegistryPageRequest> type() {
        return TYPE;
    }
}
