package com.ancientkira.mca.server.world.data;

import com.ancientkira.mca.server.BedCompatibility;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** World-owned home reservations survive logout and never set a bed's occupied block state. */
public final class PlayerBedClaims extends SavedData {
    private final Map<UUID, GlobalPos> homes = new HashMap<>();
    private PlayerBedClaims(ServerLevel world) { }
    private PlayerBedClaims(CompoundTag tag, HolderLookup.Provider provider) {
        for (String key : tag.keySet()) {
            try {
                UUID player = UUID.fromString(key);
                tag.read(key, GlobalPos.CODEC).ifPresent(home -> homes.put(player, home));
            } catch (IllegalArgumentException ignored) { }
        }
    }
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        homes.forEach((player, home) -> tag.store(player.toString(), GlobalPos.CODEC, home));
        return tag;
    }
    public static PlayerBedClaims get(ServerLevel world) {
        return WorldUtils.loadData(world.getServer().overworld(), PlayerBedClaims::new,
                PlayerBedClaims::new, "mca_player_beds");
    }
    public static BlockPos head(ServerLevel world, BlockPos pos) {
        var state = world.getBlockState(pos);
        return BedCompatibility.isBed(state) && state.getValue(BedBlock.PART) == BedPart.FOOT
                ? pos.relative(state.getValue(BedBlock.FACING)) : pos;
    }
    public static boolean reserved(ServerLevel world, BlockPos pos) {
        return get(world).homes.containsValue(GlobalPos.of(world.dimension(), head(world, pos)));
    }

    public static net.minecraft.world.entity.LivingEntity getBedOwner(ServerLevel world, BlockPos pos) {
        BlockPos targetHead = head(world, pos);
        for (var entity : world.getAllEntities()) {
            if (entity instanceof com.ancientkira.mca.entity.VillagerEntityMCA person && person.isAlive()) {
                var home = person.getBrain().getMemoryInternal(MemoryModuleType.HOME);
                if (home.isPresent() && world.dimension().equals(home.get().dimension())) {
                    if (head(world, home.get().pos()).equals(targetHead)) {
                        return person;
                    }
                }
            } else if (entity instanceof net.minecraft.world.entity.monster.piglin.Piglin piglin && piglin.isAlive()) {
                BlockPos piglinHome = com.ancientkira.mca.server.OverworldPiglins.getHome(piglin);
                if (piglinHome != null && head(world, piglinHome).equals(targetHead)) {
                    return piglin;
                }
            }
        }
        return null;
    }

    public static UUID getBedOwnerUuid(ServerLevel world, BlockPos pos) {
        net.minecraft.world.entity.LivingEntity owner = getBedOwner(world, pos);
        if (owner != null) return owner.getUUID();
        BlockPos targetHead = head(world, pos);
        return com.ancientkira.mca.server.world.data.VillageManager.get(world).findNearestVillage(targetHead, 128)
                .flatMap(village -> village.getResidentHomes().entrySet().stream()
                        .filter(e -> head(world, BlockPos.of(e.getValue())).equals(targetHead))
                        .map(Map.Entry::getKey)
                        .findFirst())
                .orElse(null);
    }

    public static boolean isBedOwnedByOther(ServerLevel world, BlockPos pos, UUID entityUuid) {
        UUID ownerUuid = getBedOwnerUuid(world, pos);
        return ownerUuid != null && (entityUuid == null || !ownerUuid.equals(entityUuid));
    }
    public static boolean release(ServerPlayer player, ServerLevel world, BlockPos pos) {
        if (player.isSpectator() || !BedCompatibility.isBed(world.getBlockState(pos))) return false;
        var claims = get(world);
        if (!claims.homes.remove(player.getUUID(), GlobalPos.of(world.dimension(), head(world, pos)))) return false;
        claims.setDirty();
        return true;
    }

    static Map<Long, String> blueprintHomes(ServerLevel world, Village village) {
        Map<Long, String> names = new HashMap<>();
        get(world).homes.forEach((owner, home) -> {
            if (!world.dimension().equals(home.dimension()) || village.getBuildingAt(home.pos()).isEmpty()
                    || world.hasChunkAt(home.pos()) && !BedCompatibility.isBed(world.getBlockState(home.pos()))) return;
            ServerPlayer online = world.getServer().getPlayerList().getPlayer(owner);
            String name = online != null ? com.ancientkira.mca.entity.ai.Messenger.getName(online)
                    : FamilyTree.get(world).getOrEmpty(owner).map(FamilyTreeNode::getName).orElse("");
            if (!name.isBlank()) names.merge(home.pos().asLong(), name, (first, second) -> first + ", " + second);
        });
        return names;
    }

    public static void claim(ServerPlayer player, ServerLevel world, BlockPos pos) {
        if (player.isSpectator() || !BedCompatibility.isBed(world.getBlockState(pos))) return;
        BlockPos bed = head(world, pos).immutable();
        var bedState = world.getBlockState(bed);
        if (!BedCompatibility.isBed(bedState) || bedState.getValue(BedBlock.OCCUPIED)) return;
        if (getBedOwnerUuid(world, bed) != null) return;

        var claims = get(world);
        GlobalPos home = GlobalPos.of(world.dimension(), bed);
        PlayerSaveData.get(player).getFamilyEntry();
        if (home.equals(claims.homes.put(player.getUUID(), home))) return;
        claims.setDirty();
    }
}
