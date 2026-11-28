package com.ancientkira.mca.entity.ai.brain.tasks;

import net.minecraft.server.level.ServerLevel;

import com.ancientkira.mca.block.TombstoneBlock;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.MemoryModuleTypeMCA;
import com.ancientkira.mca.registry.TagsMCA;
import com.ancientkira.mca.server.world.data.Building;
import com.ancientkira.mca.util.WorldUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Assigns a mourner to an occupied tombstone and an adjacent safe standing position.
 */
public class EnterGraveyardTask extends EnterBuildingTask {
    private static final int[][] HORIZONTAL_OFFSETS = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1}
    };
    private static final int[] VERTICAL_OFFSETS = {0, 1, -1};
    private static final double MOURNING_GRAVE_DISTANCE = 3.0D;
    private static final double RESERVATION_SCAN_RANGE = 256.0D;

    public EnterGraveyardTask(float speed) {
        super("graveyard", speed);
    }

    @Override
    protected Optional<BlockPos> getNextPosition(VillagerEntityMCA villager) {
        return findTarget(villager).map(target -> {
            TombstoneBlock.Data.of(villager.level().getBlockEntity(target.grave()))
                    .flatMap(TombstoneBlock.Data::getStoredEntityUuid)
                    .ifPresent(victim -> villager.getBrain().setMemory(MemoryModuleTypeMCA.MOURNING_PERSON, victim));
            villager.getBrain().setMemory(MemoryModuleTypeMCA.MOURNING_SITE, target.grave());
            villager.getBrain().setMemory(MemoryModuleTypeMCA.MOURNING_POSITION, GlobalPos.of(villager.level().dimension(), target.standingPosition()));
            villager.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
            return target.standingPosition();
        });
    }

    @Override
    protected int getCompletionRange() {
        return 0;
    }

    private Optional<MourningTarget> findTarget(VillagerEntityMCA villager) {
        Level level = villager.level();
        Optional<BlockPos> rememberedSite = villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE);
        if (rememberedSite.isPresent()) {
            BlockPos grave = rememberedSite.get();
            return isMournableTombstone(villager, grave)
                    ? findStandingPosition(level, villager, grave).map(position -> new MourningTarget(grave, position))
                    : Optional.empty();
        }

        BlockPos origin = villager.blockPosition();
        return candidates(villager)
                .distinct()
                .filter(grave -> isMournableTombstone(villager, grave))
                .sorted(Comparator.comparingInt(grave -> grave.distManhattan(origin)))
                .map(grave -> findStandingPosition(level, villager, grave).map(position -> new MourningTarget(grave, position)))
                .flatMap(Optional::stream)
                .findFirst();
    }

    public static boolean isAtMourningSite(VillagerEntityMCA villager) {
        if (!isWithinMourningArea(villager)) {
            return false;
        }

        return villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_POSITION)
                .filter(position -> position.dimension().equals(villager.level().dimension()))
                .map(GlobalPos::pos)
                .filter(villager.blockPosition()::equals)
                .isPresent();
    }

    public static boolean isWithinMourningArea(VillagerEntityMCA villager) {
        BlockPos villagerPosition = villager.blockPosition();
        return villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE)
                .filter(grave -> isMournableTombstone(villager, grave))
                .filter(grave -> grave.closerToCenterThan(villager.position(), MOURNING_GRAVE_DISTANCE))
                .filter(grave -> grave.getX() != villagerPosition.getX() || grave.getZ() != villagerPosition.getZ())
                .isPresent();
    }

    public static boolean hasValidMourningTarget(VillagerEntityMCA villager) {
        return getMourningPosition(villager).isPresent();
    }

    public static boolean hasMournableSite(VillagerEntityMCA villager) {
        return villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE)
                .filter(grave -> isMournableTombstone(villager, grave))
                .isPresent();
    }

    public static boolean hasPeriodicMourningCandidate(VillagerEntityMCA villager) {
        return candidates(villager)
                .distinct()
                .anyMatch(grave -> isMournableTombstone(villager, grave));
    }

    private static Optional<BlockPos> getMourningPosition(VillagerEntityMCA villager) {
        return villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE)
                .filter(grave -> isMournableTombstone(villager, grave))
                .flatMap(grave -> villager.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_POSITION))
                .filter(position -> position.dimension().equals(villager.level().dimension()))
                .map(GlobalPos::pos);
    }

    private static Stream<BlockPos> candidates(VillagerEntityMCA villager) {
        Stream<BlockPos> registered=getCompleteGraveyards(villager).flatMap(Building::getBlockPosStream);
        if(!(villager.level() instanceof net.minecraft.server.level.ServerLevel world))return registered;
        Stream<BlockPos> nearby=com.ancientkira.mca.server.world.data.GraveyardManager.get(world)
                .findAll(villager.getBoundingBox().inflate(48),false,true).stream();
        return Stream.concat(registered,nearby).filter(world::hasChunkAt);
    }
    private static Stream<Building> getCompleteGraveyards(VillagerEntityMCA villager) {
        return villager.getResidency().getHomeVillage()
                .stream()
                .flatMap(village -> village.getBuildingsOfType("graveyard"))
                .filter(Building::isComplete);
    }

    public static boolean hasRoomAtGrave(VillagerEntityMCA villager, BlockPos grave) {
        Map<BlockPos, Integer> reservations = getMourningReservations(villager.level(), villager, grave);
        int active = reservations.values().stream().mapToInt(Integer::intValue).sum();
        return active < 3;
    }

    private static Optional<BlockPos> findStandingPosition(Level level, VillagerEntityMCA villager, BlockPos grave) {
        Map<BlockPos, Integer> reservations = getMourningReservations(level, villager, grave);
        int active = reservations.values().stream().mapToInt(Integer::intValue).sum();
        if (active >= 3) {
            return Optional.empty();
        }
        BlockPos origin = villager.blockPosition();
        int villagerHash = villager.getUUID().hashCode();
        return getStandingPositions(grave)
                .filter(position -> reservations.getOrDefault(position, 0) == 0)
                .filter(position -> isGoodWalkTarget(level, villager, position))
                .min(Comparator
                        .comparingInt((BlockPos position) -> isOppositeSide(origin, grave, position) ? 1 : 0)
                        .thenComparingInt(position -> Math.abs(position.getY() - grave.getY()))
                        .thenComparingInt(position -> position.distManhattan(origin))
                        .thenComparingInt(position -> position.hashCode() ^ villagerHash));
    }

    private static boolean isOppositeSide(BlockPos origin, BlockPos grave, BlockPos position) {
        long approachX = (long) origin.getX() - grave.getX();
        long approachZ = (long) origin.getZ() - grave.getZ();
        long standingX = (long) position.getX() - grave.getX();
        long standingZ = (long) position.getZ() - grave.getZ();
        return approachX * standingX + approachZ * standingZ < 0L;
    }

    private static Map<BlockPos, Integer> getMourningReservations(Level level, VillagerEntityMCA villager, BlockPos grave) {
        Map<BlockPos, Integer> reservations = new HashMap<>();
        WorldUtils.getCloseEntities(level, Vec3.atCenterOf(grave), RESERVATION_SCAN_RANGE, VillagerEntityMCA.class).stream()
                .filter(other -> other != villager)
                .filter(other -> other.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_SITE).filter(grave::equals).isPresent())
                .forEach(other -> other.getBrain().getMemoryInternal(MemoryModuleTypeMCA.MOURNING_POSITION)
                        .filter(position -> position.dimension().equals(level.dimension()))
                        .map(GlobalPos::pos)
                        .ifPresent(position -> reservations.merge(position, 1, Integer::sum)));
        return reservations;
    }

    private static Stream<BlockPos> getStandingPositions(BlockPos grave) {
        return Arrays.stream(HORIZONTAL_OFFSETS)
                .flatMap(offset -> Arrays.stream(VERTICAL_OFFSETS).mapToObj(y -> grave.offset(offset[0], y, offset[1])));
    }

    private static boolean isGoodWalkTarget(Level level, VillagerEntityMCA villager, BlockPos position) {
        return villager.getNavigation().isStableDestination(position)
                && level.noBlockCollision(villager, villager.getBoundingBox().move(Vec3.atBottomCenterOf(position).subtract(villager.position())));
    }

    public static boolean isMournableTombstone(VillagerEntityMCA villager, BlockPos position) {
        Level level = villager.level();
        if(!com.ancientkira.mca.server.MourningAwareness.canSee(villager))return false;
        return level.getBlockState(position).is(TagsMCA.Blocks.TOMBSTONES)
                && TombstoneBlock.Data.of(level.getBlockEntity(position))
                .filter(TombstoneBlock.Data::hasEntity)
                .filter(data -> !data.isResurrecting())
                .filter(data -> data.getStoredEntityUuid().map(victim -> {
                    if (!(level instanceof ServerLevel world)) return true;
                    var node = com.ancientkira.mca.server.world.data.FamilyTree.get(world).getOrEmpty(victim);
                    if (node.isEmpty() || !node.get().isDeceased()
                            || !villager.getRelationships().getFamilyEntry().isFamilyMember(victim)) return false;
                    return com.ancientkira.mca.server.MourningAwareness.knows(villager,position,victim);
                }).orElse(false))
                .isPresent();
    }

    private record MourningTarget(BlockPos grave, BlockPos standingPosition) {
    }
}
