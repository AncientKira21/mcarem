package com.ancientkira.mca.entity.ai;

import com.ancientkira.mca.entity.VillagerLike;
import com.ancientkira.mca.entity.ai.brain.VillagerBrain;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public class Memories {
    public static final int MAX_HEARTS = Integer.MAX_VALUE;
    public static final int MIN_HEARTS = Integer.MIN_VALUE;
    public static final int HEART_TIER_THRESHOLD = 1000;
    private static final int FAMILY_HEART_FLOOR = -20;

    private final UUID playerUUID;
    private final VillagerBrain<?> brain;
    private int hearts;
    private boolean heartsEdited;
    private int raiderDisposition;
    public int getRaiderDisposition() { return raiderDisposition; }
    public void setRaiderDisposition(int value) { raiderDisposition = Integer.signum(value); brain.updateMemories(this); }
    private int interactionFatigue;
    private DialogueType dialogueType;
    private long lastSeen;

    public Memories(VillagerBrain<?> brain, long time, UUID uuid) {
        this.brain = brain;
        playerUUID = uuid;
        dialogueType = DialogueType.UNASSIGNED;
        lastSeen = time / 24000L;
    }

    public static <E extends Mob & VillagerLike<E>> Memories fromCNBT(E villager, @Nullable CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return null;
        return fromCNBT(villager, tag, tag.read("playerUUID", UUIDUtil.LENIENT_CODEC).orElse(new UUID(0L, 0L)));
    }

    public static <E extends Mob & VillagerLike<E>> Memories fromCNBT(E villager, @Nullable CompoundTag tag, UUID playerUuid) {
        if (tag == null || tag.isEmpty()) return null;
        Memories memories = new Memories(villager.getVillagerBrain(), villager.level().getOverworldClockTime(), playerUuid);

        memories.raiderDisposition = tag.getIntOr("raiderDisposition", 0);
        memories.hearts = tag.getInt("hearts").orElse(0);
        memories.heartsEdited = tag.getBooleanOr("heartsEdited", false);
        memories.interactionFatigue = tag.getInt("interactionFatigue").orElse(0);
        memories.dialogueType = DialogueType.byId(tag.getInt("dialogueType").orElse(0));
        memories.lastSeen = tag.getLong("lastSeen").orElse(0L);

        return memories;
    }

    public UUID getPlayerUUID() {
        return playerUUID;
    }

    public int getHearts() {
        return hearts;
    }

    public void setHearts(int value) {
        if (hearts >= HEART_TIER_THRESHOLD && value < hearts) return;
        storeHearts(value);
    }

    public void setEditedHearts(int value) {
        heartsEdited = value < FAMILY_HEART_FLOOR;
        storeHearts(value);
    }

    private void storeHearts(int value) {
        hearts = value;
        brain.updateMemories(this);
    }

    public void normalizeFamilyHearts() {
        if (!heartsEdited && hearts < FAMILY_HEART_FLOOR && brain.isRelatedTo(playerUUID)) {
            setHearts(FAMILY_HEART_FLOOR);
        }
    }

    public void modHearts(int value) {
        int next = (int) Math.clamp((long) hearts + value, MIN_HEARTS, MAX_HEARTS);
        if (next < FAMILY_HEART_FLOOR && brain.isRelatedTo(playerUUID)) {
            next = Math.max(next, heartsEdited ? Math.min(hearts, FAMILY_HEART_FLOOR) : FAMILY_HEART_FLOOR);
        }
        if (next >= FAMILY_HEART_FLOOR) heartsEdited = false;
        setHearts(next);
    }

    public int getInteractionFatigue() {
        return interactionFatigue;
    }

    public void setInteractionFatigue(int value) {
        this.interactionFatigue = value;
        brain.updateMemories(this);
    }

    public void modInteractionFatigue(int value) {
        this.interactionFatigue += value;
        brain.updateMemories(this);
    }

    public DialogueType getDialogueType() {
        return dialogueType;
    }

    public void setDialogueType(DialogueType dialogueType) {
        this.dialogueType = dialogueType;
        brain.updateMemories(this);
    }

    public long getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(int lastSeen) {
        this.lastSeen = lastSeen;
        brain.updateMemories(this);
    }

    public CompoundTag toCNBT() {
        CompoundTag nbt = new CompoundTag();

        nbt.putString("playerUUID", playerUUID.toString());
        nbt.putInt("hearts", hearts);
        if (heartsEdited) nbt.putBoolean("heartsEdited", true);
        nbt.putInt("raiderDisposition", raiderDisposition);
        nbt.putInt("interactionFatigue", interactionFatigue);
        nbt.putInt("dialogueType", dialogueType.ordinal());
        nbt.putLong("lastSeen", lastSeen);

        return nbt;
    }

}
