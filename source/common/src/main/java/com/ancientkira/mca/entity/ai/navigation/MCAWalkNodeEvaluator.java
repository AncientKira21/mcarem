package com.ancientkira.mca.entity.ai.navigation;

import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import com.ancientkira.mca.Config;
import com.ancientkira.mca.server.world.data.Village;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import java.util.Set;

public class MCAWalkNodeEvaluator extends WalkNodeEvaluator {
    private static final int MAX_CLIMBABLE_VERTICAL_OFFSET = 2;
    private static final double FLOOR_EPSILON = 1.0E-3D;
    private static final double BOX_EPSILON = 1.0E-7D;
    private final Long2BooleanMap clearanceCache = new Long2BooleanOpenHashMap();
    private final Long2BooleanMap climbableCache = new Long2BooleanOpenHashMap();
    private final BlockPos.MutableBlockPos climbablePos = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos collisionPos = new BlockPos.MutableBlockPos();
    private Village roadVillage;
    private BlockPos roadStart;
    private Set<BlockPos> roadTargets = Set.of();
    private boolean roadsOnly;
    private boolean oceanFloorWalking;
    private boolean villageWaterRoutes;
    private boolean combatWaterRoutes;
    private boolean hotTubWaterRoute;
    private final Long2BooleanMap roadCache = new Long2BooleanOpenHashMap();

    public void configureRoads(Village village, BlockPos start, Set<BlockPos> targets, boolean roadsOnly) {
        this.roadVillage = village;
        this.roadStart = start;
        this.roadTargets = Set.copyOf(targets);
        this.roadsOnly = roadsOnly;
        roadCache.clear();
    }

    @Override
    public void done() {
        this.clearanceCache.clear();
        this.climbableCache.clear();
        this.roadCache.clear();
        super.done();
    }

    @Override
    public Node getStart() {
        villageWaterRoutes = UnderwaterNavigation.canEnterVillageWater(this.mob);
        combatWaterRoutes = UnderwaterNavigation.combatWaterPursuit(this.mob);
        hotTubWaterRoute = this.mob instanceof com.ancientkira.mca.entity.VillagerEntityMCA person
                && com.ancientkira.mca.entity.ai.brain.tasks.HotTubTask.isUsingHotTubRoute(person);
        oceanFloorWalking = this.mob instanceof com.ancientkira.mca.entity.VillagerEntityMCA person && UnderwaterNavigation.floorWalking(person);
        if (oceanFloorWalking) {
            BlockPos.MutableBlockPos floor = this.mob.blockPosition().mutable();
            for (int down = 0; down < 16 && currentContext.getBlockState(floor.below()).getCollisionShape(currentContext.level(), floor.below()).isEmpty(); down++) floor.move(Direction.DOWN);
            return getStartNodeAtY(floor, floor.getY());
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int y = this.mob.getBlockY();
        BlockState state = this.currentContext.getBlockState(pos.set(this.mob.getX(), y, this.mob.getZ()));

        if (!this.mob.canStandOnFluid(state.getFluidState())
            && this.canFloat()
            && this.mob.isInWater()
            && state.getFluidState().is(FluidTags.WATER)) {
            while (state.getFluidState().is(FluidTags.WATER)) {
                state = this.currentContext.getBlockState(pos.set(this.mob.getX(), ++y, this.mob.getZ()));
            }
            return this.getStartNodeAtY(pos, y - 1);
        }

        BlockPos mobPos = this.mob.blockPosition();
        if (isClimbable(mobPos)) {
            return getClimbableNode(mobPos);
        }

        if (this.mob.onClimbable()) {
            for (int drop = 1; drop <= MAX_CLIMBABLE_VERTICAL_OFFSET; drop++) {
                BlockPos candidate = mobPos.below(drop);

                if (isClimbable(candidate)) {
                    return getClimbableNode(candidate);
                }

                if (!this.currentContext.getBlockState(candidate)
                        .isPathfindable(PathComputationType.LAND)) {
                    break;
                }
            }
        }

        return super.getStart();
    }

    private Node getStartNodeAtY(BlockPos.MutableBlockPos pos, int y) {
        BlockPos mobPos = this.mob.blockPosition();
        if (!this.canStartAt(pos.set(mobPos.getX(), y, mobPos.getZ()))) {
            AABB box = this.mob.getBoundingBox();
            if (this.canStartAt(pos.set(box.minX, y, box.minZ))
                || this.canStartAt(pos.set(box.minX, y, box.maxZ))
                || this.canStartAt(pos.set(box.maxX, y, box.minZ))
                || this.canStartAt(pos.set(box.maxX, y, box.maxZ))) {
                return this.getStartNode(pos);
            }
        }

        return this.getStartNode(new BlockPos(mobPos.getX(), y, mobPos.getZ()));
    }

    @Override
    public int getNeighbors(Node[] nodes, Node origin) {
        int nodeCount = super.getNeighbors(nodes, origin);
        nodeCount = rejectScaffoldFrameDrops(nodes, nodeCount, origin);
        if (this.mob instanceof com.ancientkira.mca.entity.VillagerEntityMCA person
                && person.getAgeState() != com.ancientkira.mca.entity.ai.relationship.AgeState.BABY) {
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos landing = TerrainSafety.gapLanding(currentContext.level(), origin.asBlockPos(), direction);
                if (landing == null || nodeCount >= nodes.length) continue;
                Node jump = getNode(landing);
                jump.type = PathType.WALKABLE;
                jump.costMalus = Math.max(jump.costMalus, 6.0F);
                if (!jump.closed) nodes[nodeCount++] = jump;
            }
        }
        if (!isClimbable(origin.x, origin.y, origin.z)) {
            return filterRoadNeighbors(nodes, nodeCount);
        }

        nodeCount = removeLargeVerticalTransitions(nodes, nodeCount, origin);
        BlockPos originPos = origin.asBlockPos();
        BlockPos above = originPos.above();
        boolean continuesUp = isClimbable(above);
        if (continuesUp) {
            nodeCount = addClimbableNode(nodes, nodeCount, above);
        } else {
            nodeCount = addUpperFloorExits(nodes, nodeCount, originPos);
        }

        BlockPos below = originPos.below();
        if (isClimbable(below)) {
            nodeCount = addClimbableNode(nodes, nodeCount, below);
        }

        return filterRoadNeighbors(nodes, nodeCount);
    }

    /** Prevent ground paths from dropping through the bottom plate of suspended scaffolding. */
    private int rejectScaffoldFrameDrops(Node[] nodes, int nodeCount, Node origin) {
        int writeIndex = 0;
        for (int i = 0; i < nodeCount; i++) {
            Node candidate = nodes[i];
            if (candidate == null || dropsThroughScaffoldFrame(origin, candidate)) {
                continue;
            }
            nodes[writeIndex++] = candidate;
        }
        for (int i = writeIndex; i < nodeCount; i++) {
            nodes[i] = null;
        }
        return writeIndex;
    }

    private boolean dropsThroughScaffoldFrame(Node origin, Node destination) {
        if (destination.y >= origin.y
                || isClimbable(origin.x, origin.y, origin.z)
                || isClimbable(destination.x, destination.y, destination.z)) {
            return false;
        }

        for (int y = origin.y; y > destination.y; y--) {
            BlockPos pos = this.collisionPos.set(destination.x, y, destination.z);
            BlockState state = this.currentContext.getBlockState(pos);
            if (state.is(net.minecraft.world.level.block.Blocks.SCAFFOLDING)
                    && state.getValue(ScaffoldingBlock.BOTTOM)) {
                return true;
            }
        }
        return false;
    }

    private int filterRoadNeighbors(Node[] nodes, int count) {
        if (!roadsOnly || roadVillage == null) {
            return count;
        }
        int kept = 0;
        for (int i = 0; i < count; i++) {
            Node node = nodes[i];
            BlockPos pos = node.asBlockPos();
            boolean road = currentContext.getBlockState(pos.below()).is(roadVillage.getPathBlock())
                    || currentContext.getBlockState(pos).is(roadVillage.getPathBlock());
            if (canUseRoadNode(pos, road)) {
                if (!road && roadVillage.getBuildingAt(pos).isEmpty() && !isClimbable(pos)) {
                    node.costMalus = Math.max(node.costMalus, 4.0F);
                }
                nodes[kept++] = node;
            }
        }
        for (int i = kept; i < count; i++) {
            nodes[i] = null;
        }
        return kept;
    }

    private boolean canUseRoadNode(BlockPos pos, boolean road) {
        long key = pos.asLong();
        if (roadCache.containsKey(key)) {
            return roadCache.get(key);
        }
        // Buildings, ladders and short connections keep doors and indoor floors accessible.
        boolean allowed = road || isClimbable(pos) || roadVillage.getBuildingAt(pos).isPresent()
                || pos.distSqr(roadStart) <= 64
                || roadTargets.stream().anyMatch(target -> pos.distSqr(target) <= 64);
        roadCache.put(key, allowed);
        return allowed;
    }

    private int removeLargeVerticalTransitions(Node[] nodes, int nodeCount, Node origin) {
        int writeIndex = 0;
        for (int i = 0; i < nodeCount; i++) {
            Node node = nodes[i];
            if (Math.abs(node.y - origin.y) <= 1) {
                nodes[writeIndex++] = node;
            }
        }

        for (int i = writeIndex; i < nodeCount; i++) {
            nodes[i] = null;
        }
        return writeIndex;
    }

    private int addUpperFloorExits(Node[] nodes, int nodeCount, BlockPos climbable) {
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            for (int rise = 1; rise <= MAX_CLIMBABLE_VERTICAL_OFFSET; rise++) {
                Node node = getStartNode(climbable.relative(direction).above(rise));
                if (node.type == PathType.OPEN || node.costMalus < 0.0F || !hasBlockClearance(node)) {
                    continue;
                }

                if (!node.closed && nodeCount < nodes.length) {
                    nodes[nodeCount++] = node;
                }
                break;
            }
        }
        return nodeCount;
    }

    private int addClimbableNode(Node[] nodes, int nodeCount, BlockPos pos) {
        Node node = getClimbableNode(pos);
        if (!node.closed && nodeCount < nodes.length) {
            nodes[nodeCount++] = node;
        }
        return nodeCount;
    }

    private Node getClimbableNode(BlockPos pos) {
        Node node = this.getNode(pos);
        node.type = PathType.WALKABLE;
        node.costMalus = Math.max(node.costMalus, 0.0F);
        return node;
    }

    @Override
    public PathType getPathType(PathfindingContext context, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        if (isClimbable(context, x, y, z)) return PathType.WALKABLE;
        PathType type = super.getPathType(context, x, y, z);
        var stateAt = context.getBlockState(pos);
        var stateBelow = context.getBlockState(pos.below());
        if (stateAt.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock
                && stateAt.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)) {
            return PathType.BLOCKED;
        }
        if (stateBelow.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock
                && stateBelow.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN)
                && !stateBelow.is(BlockTags.CLIMBABLE)) {
            return PathType.BLOCKED;
        }
        if (type == PathType.DOOR_OPEN && !TerrainSafety.solidFloor(context.level(), pos)) {
            return PathType.BLOCKED;
        }
        if ((villageWaterRoutes || combatWaterRoutes || hotTubWaterRoute) && type == PathType.WATER
                && (combatWaterRoutes || TerrainSafety.solidFloor(context.level(), pos))) return PathType.WALKABLE;
        if (TrapdoorNavigation.canOpen(context.level(),pos)) return PathType.WALKABLE;
        // Movement controls also query this evaluator after done() has cleared its mob.
        boolean allowWater = villageWaterRoutes || combatWaterRoutes || hotTubWaterRoute
                || context.level().getFluidState(context.mobPosition()).is(FluidTags.WATER);
        boolean avoidWater = !allowWater;
        if (type == PathType.LAVA || avoidWater && type == PathType.WATER) return PathType.BLOCKED;
        // A villager already beside a hazard must be able to follow dry tiles out.
        if (TerrainSafety.dangerousEdge(context.level(), pos, avoidWater)
                && !TerrainSafety.dangerousEdge(context.level(), context.mobPosition(), avoidWater)) {
            return PathType.BLOCKED;
        }
        if (context.getBlockState(pos).is(BlockTags.RAILS) && TerrainSafety.solidFloor(context.level(), pos)) {
            return PathType.WALKABLE;
        }
        return type;
    }

    @Override
    public PathType getPathTypeOfMob(PathfindingContext context, int x, int y, int z, net.minecraft.world.entity.Mob candidate) {
        PathType original = super.getPathTypeOfMob(context, x, y, z, candidate);
        if (original != PathType.BLOCKED || candidate != this.mob || context != this.currentContext
                || getPathType(context, x, y, z) != PathType.WALKABLE) return original;
        // Native volume checks round height up to whole blocks. A slab in that extra
        // space is not an obstacle when the villager's real standing hitbox clears it.
        for (PathType type : super.getPathTypeWithinMobBB(context, x, y, z)) {
            if (type != PathType.BLOCKED && type != PathType.OPEN && type != PathType.WALKABLE
                    && type != PathType.DOOR_OPEN) return original;
        }
        Node node = getNode(x, y, z);
        AABB box = getMobBoxAt(node);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX - BOX_EPSILON, box.maxY - BOX_EPSILON, box.maxZ - BOX_EPSILON))) {
            if (!context.level().getFluidState(pos).isEmpty()) return original;
        }
        return hasExactBlockClearance(box) ? PathType.WALKABLE : original;
    }

    private boolean isClimbable(BlockPos pos) {
        return isClimbable(this.currentContext, pos.getX(), pos.getY(), pos.getZ());
    }

    private boolean isClimbable(int x, int y, int z) {
        return isClimbable(this.currentContext, x, y, z);
    }

    private boolean isClimbable(PathfindingContext context, int x, int y, int z) {
        if (context != this.currentContext) {
            return context.getBlockState(this.climbablePos.set(x, y, z)).is(BlockTags.CLIMBABLE);
        }

        long key = BlockPos.asLong(x, y, z);
        if (this.climbableCache.containsKey(key)) {
            return this.climbableCache.get(key);
        }

        boolean climbable = context.getBlockState(this.climbablePos.set(x, y, z)).is(BlockTags.CLIMBABLE);
        this.climbableCache.put(key, climbable);
        return climbable;
    }

    @Nullable
    @Override
    protected Node findAcceptedNode(int x, int y, int z, int jumpSize, double nodeHeight, Direction travelDirection, PathType blockPathTypeCurrent) {
        Node node = super.findAcceptedNode(x, y, z, jumpSize, nodeHeight, travelDirection, blockPathTypeCurrent);
        if (node == null || node.costMalus < 0.0F) {
            return node;
        }

        if (shouldCheckBlockClearance(node.type) && !hasBlockClearance(node)) return null;
        if (node.type == PathType.WALKABLE && blockPathTypeCurrent == PathType.WALKABLE
                && !hasJumpHeadroom(node, nodeHeight, travelDirection)) return null;
        return node;
    }

    private boolean hasJumpHeadroom(Node landing, double takeoffY, Direction travelDirection) {
        AABB landingBox = getMobBoxAt(landing);
        double rise = landingBox.minY - FLOOR_EPSILON - takeoffY;
        if (rise <= this.mob.maxUpStep()) return true;

        // A clear landing does not guarantee enough room to rise under a doorway or overhang.
        AABB aboveTakeoff = landingBox.move(-travelDirection.getStepX(), 0, -travelDirection.getStepZ());
        double standingHead = aboveTakeoff.maxY - rise;
        return hasExactBlockClearance(new AABB(aboveTakeoff.minX, standingHead, aboveTakeoff.minZ,
                aboveTakeoff.maxX, aboveTakeoff.maxY, aboveTakeoff.maxZ));
    }

    private static boolean shouldCheckBlockClearance(PathType type) {
        return type != PathType.WALKABLE_DOOR
                && type != PathType.DOOR_OPEN
                && type != PathType.TRAPDOOR
                && type != PathType.ON_TOP_OF_TRAPDOOR;
    }

    private boolean hasBlockClearance(Node node) {
        AABB clearanceBox = getMobBoxAt(node);
        if (!Config.getInstance().villagerPathfindingCheckAllNodeCollisions
                && !PathfindingBlacklist.overlapsSpecialCollisionBlock(this.currentContext.level(), clearanceBox)) {
            return true;
        }

        long key = BlockPos.asLong(node.x, node.y, node.z);
        if (this.clearanceCache.containsKey(key)) {
            return this.clearanceCache.get(key);
        }

        boolean hasClearance = hasExactBlockClearance(clearanceBox);
        this.clearanceCache.put(key, hasClearance);
        return hasClearance;
    }

    private boolean hasExactBlockClearance(AABB clearanceBox) {
        int minX = floorMin(clearanceBox.minX);
        int maxX = floorMax(clearanceBox.maxX);
        int minY = floorMin(clearanceBox.minY);
        int maxY = floorMax(clearanceBox.maxY);
        int minZ = floorMin(clearanceBox.minZ);
        int maxZ = floorMax(clearanceBox.maxZ);
        boolean hasPartialCollision = false;

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockState state = this.currentContext.getBlockState(this.collisionPos.set(x, y, z));
                    if (state.isAir()) {
                        continue;
                    }

                    if (state.isCollisionShapeFullBlock(this.currentContext.level(), this.collisionPos)) {
                        return false;
                    }

                    if (!state.getCollisionShape(this.currentContext.level(), this.collisionPos).isEmpty()) {
                        hasPartialCollision = true;
                    }
                }
            }
        }

        return !hasPartialCollision
               || this.currentContext.level().noBlockCollision(this.mob, clearanceBox);
    }

    private AABB getMobBoxAt(Node node) {
        AABB box = this.mob.getBoundingBox();
        double floorY = this.getFloorLevel(this.collisionPos.set(node.x, node.y, node.z));
        double centerX = (box.minX + box.maxX) * 0.5D;
        double centerZ = (box.minZ + box.maxZ) * 0.5D;
        return box.move(
                node.x + 0.5D - centerX,
                floorY + FLOOR_EPSILON - box.minY,
                node.z + 0.5D - centerZ
        );
    }
    private static int floorMin(double value) {
        return (int)Math.floor(value);
    }

    private static int floorMax(double value) {
        return (int)Math.floor(value - BOX_EPSILON);
    }
}
