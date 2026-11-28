package com.ancientkira.mca.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

public record FamilyTreeSearchEntry(UUID uuid, String name, String father, String mother, boolean whitelisted) {
    public FamilyTreeSearchEntry(UUID uuid, String name, String father, String mother) {
        this(uuid, name, father, mother, false);
    }

    public static final StreamCodec<ByteBuf, FamilyTreeSearchEntry> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, FamilyTreeSearchEntry::uuid,
            ByteBufCodecs.STRING_UTF8, FamilyTreeSearchEntry::name,
            ByteBufCodecs.STRING_UTF8, FamilyTreeSearchEntry::father,
            ByteBufCodecs.STRING_UTF8, FamilyTreeSearchEntry::mother,
            ByteBufCodecs.BOOL, FamilyTreeSearchEntry::whitelisted,
            FamilyTreeSearchEntry::new
    );
}
