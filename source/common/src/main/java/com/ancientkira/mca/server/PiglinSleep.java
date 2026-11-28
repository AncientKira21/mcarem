package com.ancientkira.mca.server;

import com.ancientkira.mca.server.world.data.PlayerBedClaims;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

public final class PiglinSleep {
    private static final int BED_RANGE = 24;
    private static final Map<AbstractPiglin, Bedtime> BEDTIMES = new WeakHashMap<>();

    private static final class Bedtime {
        BlockPos bed;
        Path approach;
        long nextSearch;
        long deadline;
        long nextRoute;
    }

    private PiglinSleep() {
    }

    public static boolean beforeMovement(AbstractPiglin piglin) {
        if (!(piglin.level() instanceof ServerLevel world) || !OverworldPiglins.resident(piglin)
                || !piglin.isAlive() || piglin.isNoAi() || piglin.isSleeping()) return false;

        if (!shouldRest(world, piglin)) {
            Bedtime bedtime = BEDTIMES.remove(piglin);
            if (bedtime != null) abandon(piglin, bedtime);
            return false;
        }

        long now = world.getGameTime();
        Bedtime bedtime = BEDTIMES.computeIfAbsent(piglin, ignored -> new Bedtime());
        if (bedtime.bed != null && (now >= bedtime.deadline || !freeBed(world, bedtime.bed))) {
            abandon(piglin, bedtime);
        }
        if (bedtime.bed == null) {
            if (now < bedtime.nextSearch) return false;
            bedtime.nextSearch = now + 60;
            BlockPos assignedHome = OverworldPiglins.getHome(piglin);
            if (assignedHome != null && freeBed(world, assignedHome)
                    && piglin.distanceToSqr(Vec3.atCenterOf(assignedHome)) <= 64 * 64) {
                boolean besideBed = withinReach(world, piglin, assignedHome);
                Path path = besideBed ? null : piglin.getNavigation().createPath(assignedHome, 1);
                if (besideBed || path != null && path.canReach() && piglin.getNavigation().moveTo(path, 0.65)) {
                    bedtime.bed = assignedHome.immutable();
                    bedtime.approach = path;
                    bedtime.deadline = now + 200;
                    bedtime.nextRoute = now + 10;
                }
            }
            if (bedtime.bed == null) {
                var candidates = world.getPoiManager().findAllClosestFirstWithType(poi -> poi.is(PoiTypes.HOME),
                        pos -> freeBed(world, pos), piglin.blockPosition(), BED_RANGE, PoiManager.Occupancy.HAS_SPACE)
                        .limit(6).toList();
                for (var candidate : candidates) {
                    BlockPos bed = candidate.getSecond();
                    boolean besideBed = withinReach(world, piglin, bed);
                    Path path = besideBed ? null : piglin.getNavigation().createPath(bed, 1);
                    if (besideBed || path != null && path.canReach() && piglin.getNavigation().moveTo(path, 0.65)) {
                        bedtime.bed = bed.immutable();
                        bedtime.approach = path;
                        bedtime.deadline = now + 200;
                        bedtime.nextRoute = now + 10;
                        break;
                    }
                }
            }
            if (bedtime.bed == null) return false;
        }

        BlockPos bed = bedtime.bed;
        if (withinReach(world, piglin, bed)
                && (bed.equals(OverworldPiglins.getHome(piglin))
                || world.getPoiManager().find(poi -> poi.is(PoiTypes.HOME), bed::equals, bed,
                        1, PoiManager.Occupancy.HAS_SPACE).isPresent())) {
            abandon(piglin, bedtime);
            piglin.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            piglin.getBrain().eraseMemory(MemoryModuleType.PATH);
            piglin.getNavigation().stop();
            piglin.startSleeping(bed);
            return piglin.isSleeping();
        }

        if (now >= bedtime.nextRoute) {
            bedtime.nextRoute = now + 10;
            var navigation = piglin.getNavigation();
            if (navigation.getPath() != bedtime.approach || navigation.isDone()) {
                Path path = navigation.createPath(bed, 1);
                if (path == null || !path.canReach() || !navigation.moveTo(path, 0.65)) {
                    abandon(piglin, bedtime);
                    return false;
                }
                bedtime.approach = path;
            }
        }
        return true;
    }

    public static void wakeIfNeeded(AbstractPiglin piglin) {
        if (piglin.level() instanceof ServerLevel world && OverworldPiglins.resident(piglin)
                && piglin.isSleeping() && (!shouldRest(world, piglin)
                || piglin.getSleepingPos().filter(pos -> world.hasChunkAt(pos)
                        && BedCompatibility.isBed(world.getBlockState(pos))
                        && !PlayerBedClaims.reserved(world, pos)).isEmpty())) {
            if (piglin.getHealth() < piglin.getMaxHealth()) {
                piglin.heal(piglin.getMaxHealth() - piglin.getHealth());
            }
            piglin.stopSleeping();
        }
    }

    private static boolean shouldRest(ServerLevel world, AbstractPiglin piglin) {
        return world.isDarkOutside() && !piglin.isPassenger() && !piglin.isOnFire() && !piglin.isInLiquid()
                && piglin.getTarget() == null && !NativeSocial.hasMovementOrConversation(piglin)
                && !piglin.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                && !piglin.getBrain().hasMemoryValue(MemoryModuleType.AVOID_TARGET)
                && (piglin.getLastHurtByMob() == null || piglin.tickCount - piglin.getLastHurtByMobTimestamp() >= 100);
    }

    public static boolean freeBed(ServerLevel world, BlockPos bed) {
        if (!world.hasChunkAt(bed)) return false;
        var state = world.getBlockState(bed);
        return BedCompatibility.isBed(state) && state.getValue(BedBlock.PART) == BedPart.HEAD
                && !state.getValue(BedBlock.OCCUPIED) && !PlayerBedClaims.reserved(world, bed)
                && !InfirmaryCare.isInfirmaryBed(world, bed);
    }

    private static boolean withinReach(ServerLevel world, AbstractPiglin piglin, BlockPos bed) {
        Vec3 center = Vec3.atCenterOf(bed);
        if (piglin.position().distanceToSqr(center) > 4) return false;
        var hit = world.clip(new ClipContext(piglin.getEyePosition(), center,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, piglin));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(bed)
                || hit.getBlockPos().equals(bed.relative(world.getBlockState(bed).getValue(BedBlock.FACING).getOpposite()));
    }

    private static void abandon(AbstractPiglin piglin, Bedtime bedtime) {
        if (bedtime.approach != null && piglin.getNavigation().getPath() == bedtime.approach) {
            piglin.getNavigation().stop();
        }
        bedtime.approach = null;
        bedtime.bed = null;
    }
}
