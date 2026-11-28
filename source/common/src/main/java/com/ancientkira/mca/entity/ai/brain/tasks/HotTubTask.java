package com.ancientkira.mca.entity.ai.brain.tasks;

import com.google.common.collect.ImmutableMap;
import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.MoveState;
import com.ancientkira.mca.entity.ai.brain.VillagerTasksMCA;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Lets villagers occasionally take a short, safe dip in a small enclosed pool. */
public final class HotTubTask extends Behavior<VillagerEntityMCA> {
    private static final Map<VillagerEntityMCA, BlockPos> ACTIVE = new WeakHashMap<>();
    private static final Map<VillagerEntityMCA, Long> NEXT_VISIT = new WeakHashMap<>();
    private static final Map<VillagerEntityMCA, Long> LAST_CHECK = new WeakHashMap<>();
    private static final int SEARCH_RADIUS = 10;
    private static final int MIN_POOL_BLOCKS = 2;
    private static final int MAX_POOL_BLOCKS = 8;
    private static final int SOAK_TICKS = 20 * 12;
    private static final int TOTAL_TICKS = 20 * 30;

    private BlockPos destination;
    private long startedAt;
    private long soakingSince;

    public HotTubTask() {
        super(ImmutableMap.of(
                MemoryModuleType.WALK_TARGET, MemoryStatus.VALUE_ABSENT,
                MemoryModuleType.ATTACK_TARGET, MemoryStatus.VALUE_ABSENT
        ), TOTAL_TICKS);
    }

    /** The navigation hooks use this marker only while a villager has chosen a tub. */
    public static boolean isUsingHotTubRoute(VillagerEntityMCA person) {
        return ACTIVE.containsKey(person);
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel level, VillagerEntityMCA person) {
        if (!person.isAlive() || person.isBaby() || person.isSleeping() || person.isPassenger()
                || person.getVillagerBrain().getMoveState() != MoveState.MOVE
                || VillagerTasksMCA.isInDanger(person)
                || person.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY)
                || person.getBrain().hasMemoryValue(MemoryModuleType.HURT_BY_ENTITY)
                || person.getBrain().hasMemoryValue(MemoryModuleType.INTERACTION_TARGET)
                || person.getBrain().hasMemoryValue(MemoryModuleType.BREED_TARGET)
                || person.getVillagerBrain().getCurrentJob() != com.ancientkira.mca.entity.ai.Chore.NONE
                || person.getInteractions().getInteractingPlayer().isPresent()
                || person.getHangoutState().getBooleanOr("Active", false)) return false;

        long now = level.getGameTime();
        if (now < NEXT_VISIT.getOrDefault(person, 0L)
                || now - LAST_CHECK.getOrDefault(person, Long.MIN_VALUE / 2) < 200) return false;
        LAST_CHECK.put(person, now);
        if (person.getRandom().nextInt(6) != 0) return false;
        destination = findNearbyTub(person);
        return destination != null;
    }

    @Override
    protected void start(ServerLevel level, VillagerEntityMCA person, long time) {
        startedAt = level.getGameTime();
        soakingSince = -1;
        ACTIVE.put(person, destination);
        person.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(destination, 0.68F, 0));
    }

    @Override
    protected boolean canStillUse(ServerLevel level, VillagerEntityMCA person, long time) {
        if (destination == null || !person.isAlive() || !person.isInWater() && !person.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)
                || level.getGameTime() - startedAt > TOTAL_TICKS
                || VillagerTasksMCA.isInDanger(person)
                || person.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                || person.getVillagerBrain().getMoveState() != MoveState.MOVE) return false;

        if (person.isInWater() && person.blockPosition().distSqr(destination) <= 4) {
            if (soakingSince < 0) soakingSince = level.getGameTime();
            person.getNavigation().stop();
            person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            if (level.getGameTime() - soakingSince >= SOAK_TICKS) return false;
            if (person.getRandom().nextInt(55) == 0) {
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,
                        person.getX(), person.getY() + person.getBbHeight() + 0.15, person.getZ(),
                        1, 0.18, 0.08, 0.18, 0.0);
            }
        }
        return true;
    }

    @Override
    protected void stop(ServerLevel level, VillagerEntityMCA person, long time) {
        ACTIVE.remove(person);
        person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        person.getNavigation().stop();
        NEXT_VISIT.put(person, level.getGameTime() + 20L * (240 + person.getRandom().nextInt(480)));
        destination = null;
        soakingSince = -1;
    }

    private static BlockPos findNearbyTub(VillagerEntityMCA person) {
        BlockPos origin = person.blockPosition();
        List<BlockPos> water = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-SEARCH_RADIUS, -2, -SEARCH_RADIUS),
                origin.offset(SEARCH_RADIUS, 2, SEARCH_RADIUS))) {
            if (person.level().getFluidState(pos).is(FluidTags.WATER)
                    && person.level().getBlockState(pos.below()).isFaceSturdy(person.level(), pos.below(), Direction.UP)) {
                water.add(pos.immutable());
            }
        }
        Set<BlockPos> examined = new HashSet<>();
        return water.stream()
                .filter(pos -> !examined.contains(pos))
                .map(pos -> poolFrom(person, pos, examined))
                .filter(Objects::nonNull)
                .filter(pool -> pool.size() >= MIN_POOL_BLOCKS && pool.size() <= MAX_POOL_BLOCKS)
                .map(pool -> pool.stream().min(Comparator.comparingDouble(p -> person.position().distanceToSqr(Vec3.atCenterOf(p)))).orElse(null))
                .filter(Objects::nonNull)
                .filter(pos -> hasTubRoute(person, pos))
                .min(Comparator.comparingDouble(pos -> person.position().distanceToSqr(Vec3.atCenterOf(pos))))
                .orElse(null);
    }

    private static boolean hasTubRoute(VillagerEntityMCA person, BlockPos target) {
        ACTIVE.put(person, target);
        try {
            return person.getNavigation().createPath(target, 0) != null;
        } finally {
            ACTIVE.remove(person);
        }
    }

    private static Set<BlockPos> poolFrom(VillagerEntityMCA person, BlockPos seed, Set<BlockPos> examined) {
        Set<BlockPos> pool = new LinkedHashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(seed);
        examined.add(seed);
        int minX = seed.getX(), maxX = seed.getX(), minZ = seed.getZ(), maxZ = seed.getZ();
        while (!queue.isEmpty() && pool.size() <= MAX_POOL_BLOCKS) {
            BlockPos pos = queue.removeFirst();
            pool.add(pos);
            minX = Math.min(minX, pos.getX()); maxX = Math.max(maxX, pos.getX());
            minZ = Math.min(minZ, pos.getZ()); maxZ = Math.max(maxZ, pos.getZ());
            if (maxX - minX > 3 || maxZ - minZ > 3) return null;
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos next = pos.relative(direction);
                if (!examined.contains(next) && person.level().getFluidState(next).is(FluidTags.WATER)
                        && person.level().getBlockState(next.below()).isFaceSturdy(person.level(), next.below(), Direction.UP)) {
                    examined.add(next);
                    queue.addLast(next);
                }
            }
        }
        if (!queue.isEmpty()) return null;
        // A bath needs a rim on most sides; this excludes rivers and ponds.
        int rim = 0;
        for (BlockPos pos : pool) for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos neighbor = pos.relative(direction);
            if (!person.level().getFluidState(neighbor).is(FluidTags.WATER)
                    && !person.level().getBlockState(neighbor).getCollisionShape(person.level(), neighbor).isEmpty()) rim++;
        }
        return rim >= pool.size() * 2 ? pool : null;
    }
}
