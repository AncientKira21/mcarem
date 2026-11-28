package com.ancientkira.mca.entity.ai.brain.tasks;

import com.ancientkira.mca.entity.VillagerEntityMCA;
import com.ancientkira.mca.entity.ai.brain.VillagerTasksMCA;
import com.ancientkira.mca.entity.ai.navigation.TerrainSafety;
import com.ancientkira.mca.server.RaiderSocial;
import com.ancientkira.mca.server.UnderwaterVillageSupport;
import com.ancientkira.mca.server.VillageAlarm;
import com.ancientkira.mca.server.VillageWarfare;
import com.ancientkira.mca.server.world.data.Building;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class PanicShelterTask extends Behavior<VillagerEntityMCA> {
    private BlockPos shelter;
    private LivingEntity relative;
    private WalkTarget route;
    private boolean rainBreak;
    private boolean requiresIndoor;
    private boolean askedForHelp;
    private long nextSearch;
    private long rainClearLingerUntil;
    private BlockPos lastPos;
    private int stuckTicks;

    public PanicShelterTask() {
        super(Map.of(MemoryModuleType.WALK_TARGET, MemoryStatus.REGISTERED), 1200);
    }

    private static boolean available(VillagerEntityMCA person) {
        return com.ancientkira.mca.server.FamilyDefense.target(person).isEmpty()
                && person.isAlive() && !person.isSleeping() && !person.isKidnapped()
                && !person.isPassenger() && !VillagerTasksMCA.hasMovementOrder(person)
                && !VillageWarfare.isFunFighting(person)
                && !com.ancientkira.mca.server.RainEscort.isEscorting(person.getUUID());
    }

    private static boolean emergency(VillagerEntityMCA person) {
        return person.isTooBusyToTalk() || person.getVillagerBrain().isPanicking()
                || !person.isGuard() && !person.isHostile()
                && (VillageAlarm.active(person) || VillageAlarm.raidActive(person));
    }

    @Override
    protected boolean checkExtraStartConditions(ServerLevel world, VillagerEntityMCA person) {
        if (!available(person) || world.getGameTime() < nextSearch) return false;
        nextSearch = world.getGameTime() + 20;
        boolean danger = emergency(person);
        boolean raining = world.isRaining() || world.getRainLevel(1.0F) > 0.05F || world.getGameTime() < rainClearLingerUntil;
        if (world.isRaining()) {
            rainClearLingerUntil = world.getGameTime() + 160;
        }
        rainBreak = !danger && raining
                && !sheltered(world, person, person.blockPosition())
                && person.getInteractions().getInteractingPlayer().isEmpty() && !person.isTrading();
        if (!danger && !rainBreak) return false;

        var village = person.getResidency().getHomeVillage().or(() -> Village.findNearest(person));
        LivingEntity threat = threat(person);
        if (danger && village.isPresent()) VillageAlarm.warnNearby(person, world);
        relative = findRelative(world, person, threat, village.orElse(null));
        if (relative != null) {
            requiresIndoor = mustStayIndoors(person, threat);
            route = new WalkTarget(new EntityTracker(relative, false), danger ? 0.85F : 0.55F, requiresIndoor ? 0 : 2);
            return true;
        }

        BlockPos feet = person.blockPosition();
        if (sheltered(world, person, feet) && (threat == null || feet.distToCenterSqr(threat.position()) >= 16
                && village.isPresent() && village.get().getBuildingAt(feet)
                        .filter(room -> room.containsPos(threat.blockPosition())).isEmpty())) {
            requiresIndoor = true;
            shelter = feet;
            route = new WalkTarget(shelter, 0.55F, 0);
            return true;
        }

        if (village.isPresent()) {
            var rooms = village.get().getBuildings().values().stream()
                    .filter(room -> !room.getBuildingType().grouped() && room.getCenter().distSqr(person.blockPosition()) <= 32 * 32)
                    .filter(room -> threat == null || !room.containsPos(threat.blockPosition()))
                    .sorted(Comparator.comparingDouble(room -> room.getCenter().distSqr(person.blockPosition())))
                    .limit(6).toList();
            for (Building room : rooms) {
                for (BlockPos anchor : List.of(room.getCenter(), room.getSourceBlock())) {
                    for (BlockPos candidate : BlockPos.betweenClosed(anchor.offset(-1, -2, -1), anchor.offset(1, 2, 1))) {
                        if (room.containsPos(candidate) && sheltered(world, person, candidate)
                                && safeFromThreat(person, candidate, threat, village.get()) && reachable(person, candidate)) {
                            requiresIndoor = true;
                            shelter = candidate.immutable();
                            route = new WalkTarget(shelter, danger ? 0.85F : 0.55F, 0);
                            return true;
                        }
                    }
                }
            }
        }

        if (threat == null) {
            var candidate = BlockPos.withinManhattanStream(feet, 12, 3, 12)
                    .filter(pos -> pos.distSqr(feet) <= 144 && sheltered(world, person, pos))
                    .map(BlockPos::immutable).limit(12).filter(pos -> reachable(person, pos)).findFirst();
            if (candidate.isPresent()) {
                requiresIndoor = true;
                shelter = candidate.get();
                route = new WalkTarget(shelter, danger ? 0.85F : 0.55F, 0);
                return true;
            }
        }

        // If the attacker is in the room, an exit is safer than standing inside that room.
        if (threat != null) {
            for (int attempt = 0; attempt < 4; attempt++) {
                Vec3 escape = DefaultRandomPos.getPosAway(person, 14, 5, threat.position());
                if (escape == null) continue;
                BlockPos pos = BlockPos.containing(escape);
                if (safeFromThreat(person, pos, threat, village.orElse(null)) && reachable(person, pos)) {
                    requiresIndoor = false;
                    shelter = pos;
                    route = new WalkTarget(shelter, 0.9F, 0);
                    return true;
                }
            }
        }
        return false;
    }

    private LivingEntity findRelative(ServerLevel world, VillagerEntityMCA person, LivingEntity threat, Village village) {
        var spouse = person.getRelationships().getPartnerUUID().orElse(null);
        boolean stayIndoors = mustStayIndoors(person, threat);
        return world.getEntitiesOfClass(LivingEntity.class, person.getBoundingBox().inflate(32), other ->
                        other != person && other.isAlive() && other != threat
                                && (other instanceof VillagerEntityMCA || other instanceof ServerPlayer)
                                && RaiderSocial.isFamily(person, other)
                                && (!stayIndoors || sheltered(world, person, other.blockPosition()))
                                && safeFromThreat(person, other.blockPosition(), threat, village))
                .stream().sorted(Comparator.<LivingEntity, Boolean>comparing(other -> !other.getUUID().equals(spouse))
                        .thenComparing(other -> !RaiderSocial.isFamily(person, other))
                        .thenComparingDouble(person::distanceToSqr))
                .limit(6).filter(other -> reachable(person, other.blockPosition())).findFirst().orElse(null);
    }

    private boolean mustStayIndoors(VillagerEntityMCA person, LivingEntity threat) {
        return rainBreak || threat == null && (VillageAlarm.active(person) || VillageAlarm.raidActive(person));
    }

    private static LivingEntity threat(VillagerEntityMCA person) {
        LivingEntity attacker = person.getLastHurtByMob();
        if (attacker != null && attacker.isAlive() && attacker.level() == person.level()
                && person.tickCount - person.getLastHurtByMobTimestamp() <= 200
                && person.distanceToSqr(attacker) < 32 * 32) return attacker;
        return person.getBrain().getMemoryInternal(MemoryModuleType.NEAREST_HOSTILE)
                .filter(LivingEntity::isAlive).orElse(null);
    }

    private static boolean safeFromThreat(VillagerEntityMCA person, BlockPos destination, LivingEntity threat, Village village) {
        if (threat == null) return true;
        double separation = destination.distToCenterSqr(threat.position());
        return separation >= 16 && separation > person.distanceToSqr(threat)
                && (village == null || village.getBuildingAt(destination)
                        .filter(room -> room.containsPos(threat.blockPosition())).isEmpty());
    }

    public static BlockPos findIndoorShelter(ServerLevel world, VillagerEntityMCA person) {
        BlockPos feet = person.blockPosition();
        if (sheltered(world, person, feet)) return feet;

        var bedPos = person.getSleepingPos().or(() -> person.getBrain().getMemory(MemoryModuleType.HOME).map(net.minecraft.core.GlobalPos::pos));
        if (bedPos.isPresent() && sheltered(world, person, bedPos.get()) && reachable(person, bedPos.get())) {
            return bedPos.get();
        }

        var village = person.getResidency().getHomeVillage().or(() -> Village.findNearest(person));
        if (village.isPresent()) {
            var rooms = village.get().getBuildings().values().stream()
                    .filter(room -> !room.getBuildingType().grouped() && room.getCenter().distSqr(feet) <= 48 * 48)
                    .sorted(Comparator.comparingDouble(room -> room.getCenter().distSqr(feet)))
                    .limit(6).toList();
            for (Building room : rooms) {
                for (BlockPos anchor : List.of(room.getCenter(), room.getSourceBlock())) {
                    for (BlockPos candidate : BlockPos.betweenClosed(anchor.offset(-1, -2, -1), anchor.offset(1, 2, 1))) {
                        if (room.containsPos(candidate) && sheltered(world, person, candidate) && reachable(person, candidate)) {
                            return candidate.immutable();
                        }
                    }
                }
            }
        }

        var candidate = BlockPos.withinManhattanStream(feet, 16, 4, 16)
                .filter(pos -> pos.distSqr(feet) <= 256 && sheltered(world, person, pos))
                .map(BlockPos::immutable).limit(16).filter(pos -> reachable(person, pos)).findFirst();
        return candidate.orElse(null);
    }

    public static boolean reachable(VillagerEntityMCA person, BlockPos destination) {
        if (person.blockPosition().equals(destination)) return true;
        if (person.blockPosition().distSqr(destination) <= 16) return true;
        var path = person.getNavigation().createPath(destination, 1);
        return path != null && (path.canReach() || path.getDistToTarget() <= 3.0F || path.getNodeCount() > 0);
    }

    public static boolean sheltered(ServerLevel world, VillagerEntityMCA person, BlockPos pos) {
        if (!world.hasChunkAt(pos) || world.canSeeSky(pos) || !TerrainSafety.solidFloor(world, pos)) return false;
        if (world.isRaining() && world.isRainingAt(pos)) return false;
        var village = person.getResidency().getHomeVillage().or(() -> Village.findNearest(person));
        if (village.isPresent() && village.get().getBuildingAt(pos).isPresent()) {
            return true;
        }
        // Eaves check: If any immediate horizontal neighbor has open sky, this spot is right next to a building
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            if (world.canSeeSky(pos.relative(dir))) return false;
        }
        // Ensure there is a real room ceiling overhead (2-5 blocks up)
        boolean hasCeiling = false;
        for (int y = 2; y <= 5; y++) {
            BlockPos above = pos.above(y);
            if (!world.hasChunkAt(above)) return false;
            var state = world.getBlockState(above);
            if (!state.isAir() && !state.getCollisionShape(world, above).isEmpty()
                    && !state.is(net.minecraft.tags.BlockTags.LEAVES)) {
                hasCeiling = true;
                break;
            }
        }
        if (!hasCeiling || !enclosed(world, pos)) return false;
        boolean flooded = UnderwaterVillageSupport.isAroundUnderwaterVillage(world, pos);
        return !TerrainSafety.dangerousEdge(world, pos, !flooded)
                && (flooded || world.getFluidState(pos).isEmpty())
                && !world.getBlockCollisions(person, person.getBoundingBox().move(
                        Vec3.atBottomCenterOf(pos).subtract(person.position()))).iterator().hasNext();
    }

    private static boolean enclosed(ServerLevel world, BlockPos pos) {
        if (world.getBlockState(pos).getBlock() instanceof DoorBlock
                || world.getBlockState(pos.above()).getBlock() instanceof DoorBlock) return false;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            boolean wall = false;
            for (int step = 1; step <= 8; step++) {
                BlockPos beside = pos.relative(direction, step);
                if (!world.hasChunkAt(beside)) return false;
                var lower = world.getBlockState(beside);
                var upper = world.getBlockState(beside.above());
                // Fences and garden walls do NOT enclose indoor rooms!
                if (lower.is(net.minecraft.tags.BlockTags.FENCES) || lower.is(net.minecraft.tags.BlockTags.FENCE_GATES)
                        || lower.is(net.minecraft.tags.BlockTags.WALLS)) {
                    return false;
                }
                if (lower.getBlock() instanceof DoorBlock || upper.getBlock() instanceof DoorBlock
                        || !lower.getCollisionShape(world, beside).isEmpty()
                        && !upper.getCollisionShape(world, beside.above()).isEmpty()) {
                    wall = true;
                    break;
                }
                if (world.canSeeSky(beside)) return false;
            }
            if (!wall) return false;
        }
        return true;
    }

    @Override protected boolean canStillUse(ServerLevel world, VillagerEntityMCA person, long time) {
        if (route == null || !available(person)) return false;
        boolean currentlyRaining = world.isRaining() || world.getRainLevel(1.0F) > 0.05F || time < rainClearLingerUntil;
        if (world.isRaining()) {
            rainClearLingerUntil = time + 160;
        }
        if (rainBreak ? !currentlyRaining || emergency(person) : !emergency(person)) return false;
        if (relative != null && (!relative.isAlive() || relative.level() != world || person.distanceToSqr(relative) > 32 * 32)) return false;
        BlockPos destination = route.getTarget().currentBlockPosition();
        LivingEntity danger = threat(person);
        if (danger != null) {
            var village = person.getResidency().getHomeVillage().or(() -> Village.findNearest(person)).orElse(null);
            // Once arrived, equal separation is safe as long as the threat stays out of this room.
            if (destination.distToCenterSqr(danger.position()) < 16
                    || village != null && village.getBuildingAt(destination)
                    .filter(room -> room.containsPos(danger.blockPosition())).isPresent()) return false;
        }
        return !(requiresIndoor || relative != null && mustStayIndoors(person, danger))
                || sheltered(world, person, destination);
    }

    @Override protected void tick(ServerLevel world, VillagerEntityMCA person, long time) {
        BlockPos currentPos = person.blockPosition();
        if (lastPos != null && lastPos.equals(currentPos)) {
            stuckTicks++;
            if (stuckTicks > 25) { // Stuck against fence or obstacle!
                stuckTicks = 0;
                person.getNavigation().stop();
                nextSearch = 0; // Trigger recalculation immediately
                return;
            }
        } else {
            lastPos = currentPos;
            stuckTicks = 0;
        }

        boolean arrived = relative == null ? currentPos.equals(shelter) : person.distanceToSqr(relative) <= 9;
        if (!arrived || requiresIndoor && !sheltered(world, person, currentPos)) {
            person.setPathfindingMalus(net.minecraft.world.level.pathfinder.PathType.FENCE, -1.0F);
            person.getBrain().setMemory(MemoryModuleType.WALK_TARGET, route);
            return;
        }
        person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        person.getNavigation().stop();
        if (relative != null) {
            person.getLookControl().setLookAt(relative, 30, 30);
            if (!rainBreak && !askedForHelp && relative instanceof ServerPlayer player) {
                person.sendChatMessage(net.minecraft.network.chat.Component.translatable("mca.panic.relative_help"), player);
                askedForHelp = true;
            }
        }
    }

    @Override protected void stop(ServerLevel world, VillagerEntityMCA person, long time) {
        if (route != null && person.getBrain().getMemoryInternal(MemoryModuleType.WALK_TARGET).orElse(null) == route) {
            person.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            person.getNavigation().stop();
        }
        shelter = null;
        relative = null;
        route = null;
        askedForHelp = false;
        lastPos = null;
        stuckTicks = 0;
    }
}
