package com.ancientkira.mca.network.c2s;

import com.ancientkira.mca.MCA;
import com.ancientkira.mca.network.HandleablePayload;
import com.ancientkira.mca.server.world.data.Village;
import com.ancientkira.mca.server.world.data.VillageManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** A single setting update so simultaneous blueprint edits do not overwrite unrelated values. */
public record SaveVillageMessage(int id, int setting, float value, String pathBlock) implements HandleablePayload {
    public static final int TAXES = 0;
    public static final int POPULATION_THRESHOLD = 1;
    public static final int MARRIAGE_THRESHOLD = 2;
    public static final int PATH_BLOCK = 3;

    public static final CustomPacketPayload.Type<SaveVillageMessage> TYPE = new CustomPacketPayload.Type<>(MCA.locate("save_village"));
    public static final StreamCodec<FriendlyByteBuf, SaveVillageMessage> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.INT, SaveVillageMessage::id,
            ByteBufCodecs.VAR_INT, SaveVillageMessage::setting,
            ByteBufCodecs.FLOAT, SaveVillageMessage::value,
            ByteBufCodecs.STRING_UTF8, SaveVillageMessage::pathBlock,
            SaveVillageMessage::new
    );

    public SaveVillageMessage(Village village, int setting) {
        this(village.getId(), setting, switch (setting) {
            case TAXES -> village.getTaxes();
            case POPULATION_THRESHOLD -> village.getPopulationThreshold();
            case MARRIAGE_THRESHOLD -> village.getMarriageThreshold();
            default -> 0.0f;
        }, setting == PATH_BLOCK ? village.getPathBlockId().toString() : "");
    }

    @Override
    public void handleServer(ServerPlayer player) {
        VillageManager.get(player.level()).getOrEmpty(id).ifPresent(village -> {
            switch (setting) {
                case TAXES -> village.setTaxes(value);
                case POPULATION_THRESHOLD -> village.setPopulationThreshold(value);
                case MARRIAGE_THRESHOLD -> village.setMarriageThreshold(value);
                case PATH_BLOCK -> {
                    Identifier block = Identifier.tryParse(pathBlock);
                    if (block != null) village.setPathBlock(block);
                }
                default -> { }
            }
        });
    }

    @Override
    public Type<SaveVillageMessage> type() {
        return TYPE;
    }
}
