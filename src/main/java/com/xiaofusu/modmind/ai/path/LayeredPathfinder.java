package com.xiaofusu.modmind.ai.path;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import com.xiaofusu.modmind.ai.context.ContextConstraint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

/**
 * Worker-side ground A*. It evaluates only the immutable {@link PathSnapshot}
 * and {@link PathCapabilities}; no network, Level, entity or mutable evaluator
 * is touched. The search keeps vanilla jump, door, water and sun-avoidance
 * action nodes and only compacts collinear ordinary walk nodes afterwards.
 */
final class LayeredPathfinder {
    private static final float HEURISTIC_SCALE = 1.5F;
    private static final int NEIGHBOR_BUFFER = 32;
    private static final int COARSE_SHIFT = 2;
    private static final float NEAR_DISTANCE = 16.0F;
    private static final int MAX_COARSE_CELLS = 512;

    private LayeredPathfinder() {
    }

    record Outcome(PathService.Status status, @Nullable Path path, int visited, boolean reached) {
    }

    static Outcome find(
            PathSnapshot snapshot,
            PathCapabilities capabilities,
            double startX,
            double startY,
            double startZ,
            BlockPos requestedTarget,
            int accuracy,
            int maxVisitedNodes,
            long deadlineNanos,
            List<ContextConstraint> constraints) {
        if (!snapshot.contains((int)Math.floor(startX), (int)Math.floor(startY), (int)Math.floor(startZ))
                || !snapshot.contains(requestedTarget.getX(), requestedTarget.getY(), requestedTarget.getZ())) {
            return new Outcome(PathService.Status.UNSUPPORTED, null, 0, false);
        }

        Search search = new Search(
                snapshot,
                capabilities,
                startX,
                startY,
                startZ,
                requestedTarget,
                Math.max(0, accuracy),
                Math.max(256, maxVisitedNodes),
                deadlineNanos,
                List.copyOf(constraints));
        return search.run();
    }

    private static final class Search {
        private final PathSnapshot snapshot;
        private final PathCapabilities capabilities;
        private final double startX;
        private final double startY;
        private final double startZ;
        private final BlockPos requestedTarget;
        private final int accuracy;
        private final int maxVisitedNodes;
        private final long deadlineNanos;
        private final List<ContextConstraint> constraints;
        private final TypeResolver types;
        private final Map<Long, Node> nodes = new HashMap<>();
        private final PriorityQueue<QueueEntry> open = new PriorityQueue<>(
                Comparator.comparingDouble((QueueEntry entry) -> entry.f)
                        .thenComparingDouble(entry -> entry.node.h));
        private final Node[] neighborBuffer = new Node[NEIGHBOR_BUFFER];
        private final Node[] reusableNeighbors = new Node[Direction.Plane.HORIZONTAL.length()];
        private final BlockPos startBlock;
        private Node startNode;
        private final Node targetNode;
        private final BlockPos targetPos;
        private final float maxRange;
        private Node bestNode;
        private @Nullable Set<Long> corridor;
        private int visited;
        private boolean budgetExhausted;

        private Search(
                PathSnapshot snapshot,
                PathCapabilities capabilities,
                double startX,
                double startY,
                double startZ,
                BlockPos requestedTarget,
                int accuracy,
                int maxVisitedNodes,
                long deadlineNanos,
                List<ContextConstraint> constraints) {
            this.snapshot = snapshot;
            this.capabilities = capabilities;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.requestedTarget = requestedTarget;
            this.accuracy = accuracy;
            this.maxVisitedNodes = maxVisitedNodes;
            this.deadlineNanos = deadlineNanos;
            this.constraints = constraints;
            this.targetPos = this.surfaceTarget(requestedTarget);
            this.targetNode = new Node(this.targetPos.getX(), this.targetPos.getY(), this.targetPos.getZ());
            this.startBlock = new BlockPos(
                    (int)Math.floor(startX),
                    this.startFloorY(),
                    (int)Math.floor(startZ));
            this.types = new TypeResolver(snapshot, capabilities, this.startBlock);
            this.maxRange = Math.max(capabilities.followRange(), 16.0F);
            this.resetSearch();
        }

        private Outcome run() {
            if (this.startNode == null) {
                return new Outcome(PathService.Status.UNREACHABLE, null, 0, false);
            }

            if (this.distance(this.startNode, this.targetNode) > NEAR_DISTANCE) {
                Set<Long> coarse = this.computeCorridor();
                if (coarse != null) {
                    this.corridor = coarse;
                }
            }

            Outcome first = this.runOnce();
            if (this.corridor != null && first.status() == PathService.Status.UNREACHABLE) {
                // The coarse corridor is only a search-space hint. Never let it
                // turn a reachable destination into UNREACHABLE.
                this.corridor = null;
                if (!this.resetSearch()) {
                    return first;
                }

                return this.runOnce();
            }

            return first;
        }

        private Outcome runOnce() {
            this.startNode.g = 0.0F;
            this.startNode.walkedDistance = 0.0F;
            this.startNode.h = this.heuristic(this.startNode) * HEURISTIC_SCALE;
            this.startNode.f = this.startNode.h;
            this.bestNode = this.startNode;
            this.open.add(new QueueEntry(this.startNode, this.startNode.f));
            Node goal = null;

            while (!this.open.isEmpty()) {
                QueueEntry entry = this.open.poll();
                Node node = entry.node;
                if (node.closed || entry.f != node.f) {
                    continue;
                }

                if (this.visited >= this.maxVisitedNodes) {
                    this.budgetExhausted = true;
                    break;
                }

                if ((this.visited & 63) == 0 && System.nanoTime() > this.deadlineNanos) {
                    this.budgetExhausted = true;
                    break;
                }

                this.visited++;
                node.closed = true;
                if (this.isGoal(node)) {
                    goal = node;
                    break;
                }

                if (this.distance(node, this.targetNode) < this.distance(this.bestNode, this.targetNode)) {
                    this.bestNode = node;
                }

                if (node.distanceTo(this.startNode) >= this.maxRange) {
                    continue;
                }

                int count = this.getNeighbors(this.neighborBuffer, node);
                for (int index = 0; index < count; index++) {
                    Node neighbor = this.neighborBuffer[index];
                    float step = this.distance(node, neighbor);
                    neighbor.walkedDistance = node.walkedDistance + step;
                    float cost = node.g + step + neighbor.costMalus;
                    if (neighbor.walkedDistance < this.maxRange
                            && !neighbor.closed
                            && cost < neighbor.g) {
                        neighbor.cameFrom = node;
                        neighbor.g = cost;
                        neighbor.h = this.heuristic(neighbor) * HEURISTIC_SCALE;
                        neighbor.f = neighbor.g + neighbor.h;
                        this.open.add(new QueueEntry(neighbor, neighbor.f));
                    }
                }
            }

            if (goal != null) {
                Path path = this.reconstruct(goal, true);
                if (path != null) {
                    path = this.trimForSun(path);
                }

                return new Outcome(
                        path == null ? PathService.Status.UNREACHABLE : PathService.Status.SUCCESS,
                        path,
                        this.visited,
                        path != null && path.canReach());
            }

            Path partial = this.reconstruct(this.bestNode, false);
            return new Outcome(
                    this.budgetExhausted
                            ? PathService.Status.NODE_BUDGET_EXHAUSTED
                            : PathService.Status.UNREACHABLE,
                    partial != null && partial.getNodeCount() > 1 ? partial : null,
                    this.visited,
                    false);
        }

        private boolean resetSearch() {
            this.nodes.clear();
            this.open.clear();
            this.visited = 0;
            this.startNode = this.createStartNode();
            this.bestNode = this.startNode;
            this.budgetExhausted = false;
            return this.startNode != null;
        }

        private @Nullable Set<Long> computeCorridor() {
            CoarseCell start = new CoarseCell(
                    this.startNode.x >> COARSE_SHIFT,
                    this.startNode.y >> COARSE_SHIFT,
                    this.startNode.z >> COARSE_SHIFT);
            CoarseCell goal = new CoarseCell(
                    this.targetNode.x >> COARSE_SHIFT,
                    this.targetNode.y >> COARSE_SHIFT,
                    this.targetNode.z >> COARSE_SHIFT);
            if (start.equals(goal)) {
                return Set.copyOf(this.expandedCorridor(Set.of(start)));
            }

            ArrayDeque<CoarseCell> open = new ArrayDeque<>();
            Map<CoarseCell, CoarseCell> cameFrom = new HashMap<>();
            Set<CoarseCell> visited = new HashSet<>();
            open.add(start);
            visited.add(start);
            int visitedCount = 0;
            boolean found = false;
            while (!open.isEmpty() && visitedCount < MAX_COARSE_CELLS) {
                CoarseCell current = open.poll();
                visitedCount++;
                if (current.equals(goal)) {
                    found = true;
                    break;
                }

                for (int axis = 0; axis < 3; axis++) {
                    for (int sign = -1; sign <= 1; sign += 2) {
                        CoarseCell next = switch (axis) {
                            case 0 -> new CoarseCell(current.x + sign, current.y, current.z);
                            case 1 -> new CoarseCell(current.x, current.y + sign, current.z);
                            default -> new CoarseCell(current.x, current.y, current.z + sign);
                        };
                        if (!visited.add(next) || !this.coarseAvailable(next, start, goal)) {
                            continue;
                        }

                        cameFrom.put(next, current);
                        open.add(next);
                    }
                }
            }

            if (!found) {
                return null;
            }

            Set<CoarseCell> cells = new HashSet<>();
            CoarseCell cursor = goal;
            cells.add(cursor);
            while (!cursor.equals(start)) {
                cursor = cameFrom.get(cursor);
                if (cursor == null) {
                    return null;
                }

                cells.add(cursor);
            }

            return Set.copyOf(this.expandedCorridor(cells));
        }

        private Set<Long> expandedCorridor(Set<CoarseCell> cells) {
            Set<Long> expanded = new HashSet<>();
            for (CoarseCell cell : cells) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            expanded.add(BlockPos.asLong(
                                    cell.x + dx,
                                    cell.y + dy,
                                    cell.z + dz));
                        }
                    }
                }
            }

            return expanded;
        }

        private boolean coarseAvailable(CoarseCell cell, CoarseCell start, CoarseCell goal) {
            if (cell.equals(start) || cell.equals(goal)) {
                return true;
            }

            int x = (cell.x << COARSE_SHIFT) + 2;
            int z = (cell.z << COARSE_SHIFT) + 2;
            int baseY = cell.y << COARSE_SHIFT;
            for (int y = baseY; y < baseY + (1 << COARSE_SHIFT); y++) {
                if (!this.snapshot.contains(x, y, z) || !this.allowed(x, y, z)) {
                    continue;
                }

                PathType type = this.types.typeOfMob(x, y, z);
                if (type != PathType.OPEN
                        && type != PathType.BLOCKED
                        && this.capabilities.malus(type) >= 0.0F) {
                    return true;
                }
            }

            return false;
        }

        private record CoarseCell(int x, int y, int z) {
        }

        private boolean isGoal(Node node) {
            return node.distanceManhattan(this.targetNode) <= this.accuracy;
        }

        private float heuristic(Node node) {
            return node.distanceTo(this.targetNode);
        }

        private float distance(Node first, Node second) {
            return first.distanceTo(second);
        }

        private @Nullable Path reconstruct(Node end, boolean reached) {
            if (end == null) {
                return null;
            }

            List<Node> path = new ArrayList<>();
            Node cursor = end;
            path.add(cursor);
            while (cursor.cameFrom != null) {
                cursor = cursor.cameFrom;
                path.add(cursor);
            }

            Collections.reverse(path);
            if (reached) {
                path = compact(path);
            }

            return new Path(path, this.targetPos, reached);
        }

        /**
         * Only removes intermediate nodes of a straight run of ordinary walk
         * nodes. Jumps, doors, water and other action nodes are never crossed.
         */
        private static List<Node> compact(List<Node> path) {
            if (path.size() < 3) {
                return path;
            }

            List<Node> compacted = new ArrayList<>(path.size());
            compacted.add(path.get(0));
            int index = 1;
            while (index < path.size() - 1) {
                Node previous = compacted.get(compacted.size() - 1);
                Node current = path.get(index);
                Node next = path.get(index + 1);
                if (isOrdinary(previous) && isOrdinary(current) && isOrdinary(next)
                        && sameDirection(previous, current, next)) {
                    index++;
                    continue;
                }

                compacted.add(current);
                index++;
            }

            compacted.add(path.get(path.size() - 1));
            return compacted;
        }

        private static boolean isOrdinary(Node node) {
            return node.type == PathType.OPEN || node.type == PathType.WALKABLE;
        }

        private static boolean sameDirection(Node first, Node second, Node third) {
            if (first.y != second.y || second.y != third.y) {
                return false;
            }

            int firstDx = Integer.signum(second.x - first.x);
            int firstDz = Integer.signum(second.z - first.z);
            int secondDx = Integer.signum(third.x - second.x);
            int secondDz = Integer.signum(third.z - second.z);
            return firstDx == secondDx && firstDz == secondDz && (firstDx != 0 || firstDz != 0);
        }

        private @Nullable Path trimForSun(Path path) {
            if (!this.capabilities.avoidSun() || path.getNodeCount() == 0) {
                return path;
            }

            int startY = (int)Math.floor(this.startY + 0.5D);
            if (this.snapshot.canSeeSky(this.startBlock.getX(), startY, this.startBlock.getZ())) {
                return path;
            }

            for (int index = 0; index < path.getNodeCount(); index++) {
                Node node = path.getNode(index);
                if (this.snapshot.canSeeSky(node.x, node.y, node.z)) {
                    return index <= 0 ? null : truncate(path, index);
                }
            }

            return path;
        }

        private static Path truncate(Path path, int nodeCount) {
            List<Node> nodes = new ArrayList<>(nodeCount);
            for (int index = 0; index < nodeCount; index++) {
                nodes.add(path.getNode(index));
            }

            return new Path(nodes, path.getTarget(), false);
        }

        private @Nullable Node createStartNode() {
            int blockY = this.startFloorY();
            int blockX = this.startBlock.getX();
            int blockZ = this.startBlock.getZ();
            if (this.canStartAt(blockX, blockY, blockZ)) {
                return this.createNode(blockX, blockY, blockZ, this.cachedType(blockX, blockY, blockZ));
            }

            double halfWidth = this.capabilities.width() / 2.0D;
            double minX = this.startX - halfWidth;
            double maxX = this.startX + halfWidth;
            double minZ = this.startZ - halfWidth;
            double maxZ = this.startZ + halfWidth;
            int[][] corners = {
                    {(int)Math.floor(minX), (int)Math.floor(minZ)},
                    {(int)Math.floor(minX), (int)Math.floor(maxZ)},
                    {(int)Math.floor(maxX), (int)Math.floor(minZ)},
                    {(int)Math.floor(maxX), (int)Math.floor(maxZ)}
            };
            for (int[] corner : corners) {
                if (this.canStartAt(corner[0], blockY, corner[1])) {
                    return this.createNode(
                            corner[0],
                            blockY,
                            corner[1],
                            this.cachedType(corner[0], blockY, corner[1]));
                }
            }

            return null;
        }

        private int startFloorY() {
            int blockY = (int)Math.floor(this.startY);
            BlockState state = this.snapshot.getBlockState(
                    (int)Math.floor(this.startX),
                    blockY,
                    (int)Math.floor(this.startZ));
            if (this.canStandOnFluid(state.getFluidState())) {
                while (this.canStandOnFluid(state.getFluidState()) && blockY < this.snapshot.maxY()) {
                    blockY++;
                    state = this.snapshot.getBlockState(
                            (int)Math.floor(this.startX),
                            blockY,
                            (int)Math.floor(this.startZ));
                }

                return blockY - 1;
            }

            if (this.capabilities.canFloat() && this.capabilities.inWater()) {
                while (blockY < this.snapshot.maxY()
                        && state.is(Blocks.WATER)) {
                    blockY++;
                    state = this.snapshot.getBlockState(
                            (int)Math.floor(this.startX),
                            blockY,
                            (int)Math.floor(this.startZ));
                }

                return blockY - 1;
            }

            if (this.capabilities.onGround()) {
                return (int)Math.floor(this.startY + 0.5D);
            }

            return blockY;
        }

        private boolean canStandOnFluid(FluidState fluid) {
            if (fluid.is(FluidTags.WATER)) {
                return this.capabilities.canStandOnWater();
            }

            if (fluid.is(FluidTags.LAVA)) {
                return this.capabilities.canStandOnLava();
            }

            return false;
        }

        private boolean canStartAt(int x, int y, int z) {
            if (!this.snapshot.contains(x, y, z) || !this.allowed(x, y, z)) {
                return false;
            }

            PathType type = this.cachedType(x, y, z);
            return type != PathType.OPEN && this.capabilities.malus(type) >= 0.0F;
        }

        private BlockPos surfaceTarget(BlockPos target) {
            if (this.capabilities.canPathToTargetsBelowSurface()) {
                return target;
            }

            BlockPos pos = target;
            if (this.snapshot.getBlockState(pos).isAir()) {
                BlockPos.MutableBlockPos cursor = pos.mutable();
                cursor.move(Direction.DOWN);
                while (cursor.getY() >= this.snapshot.worldMinY()
                        && this.snapshot.getBlockState(cursor).isAir()) {
                    cursor.move(Direction.DOWN);
                }

                if (cursor.getY() >= this.snapshot.worldMinY()) {
                    return cursor.above();
                }

                cursor.set(pos.getX(), pos.getY() + 1, pos.getZ());
                while (cursor.getY() <= this.snapshot.maxY()
                        && this.snapshot.getBlockState(cursor).isAir()) {
                    cursor.move(Direction.UP);
                }

                pos = cursor.immutable();
            }

            if (!this.snapshot.getBlockState(pos).isSolid()) {
                return pos;
            }

            BlockPos.MutableBlockPos cursor = pos.mutable().move(Direction.UP);
            while (cursor.getY() <= this.snapshot.maxY()
                    && this.snapshot.getBlockState(cursor).isSolid()) {
                cursor.move(Direction.UP);
            }

            return cursor.immutable();
        }

        private int getNeighbors(Node[] output, Node node) {
            int accepted = 0;
            int verticalDeltaLimit = 0;
            PathType above = this.cachedType(node.x, node.y + 1, node.z);
            PathType here = this.cachedType(node.x, node.y, node.z);
            if (this.capabilities.malus(above) >= 0.0F && here != PathType.STICKY_HONEY) {
                verticalDeltaLimit = (int)Math.floor(Math.max(1.0F, (float)this.capabilities.maxStep()));
            }

            double floorLevel = this.floorLevel(node.x, node.y, node.z);
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                Node neighbor = this.findAcceptedNode(
                        node.x + direction.getStepX(),
                        node.y,
                        node.z + direction.getStepZ(),
                        verticalDeltaLimit,
                        floorLevel,
                        direction,
                        here);
                this.reusableNeighbors[direction.get2DDataValue()] = neighbor;
                if (this.isNeighborValid(neighbor, node)) {
                    output[accepted++] = neighbor;
                }
            }

            for (Direction direction : Direction.Plane.HORIZONTAL) {
                Direction clockwise = direction.getClockWise();
                if (this.isDiagonalValid(
                        node,
                        this.reusableNeighbors[direction.get2DDataValue()],
                        this.reusableNeighbors[clockwise.get2DDataValue()])) {
                    Node diagonal = this.findAcceptedNode(
                            node.x + direction.getStepX() + clockwise.getStepX(),
                            node.y,
                            node.z + direction.getStepZ() + clockwise.getStepZ(),
                            verticalDeltaLimit,
                            floorLevel,
                            direction,
                            here);
                    if (this.isDiagonalValid(diagonal)) {
                        output[accepted++] = diagonal;
                    }
                }
            }

            return accepted;
        }

        private boolean isNeighborValid(@Nullable Node neighbor, Node node) {
            return neighbor != null
                    && !neighbor.closed
                    && (neighbor.costMalus >= 0.0F || node.costMalus < 0.0F);
        }

        private boolean isDiagonalValid(Node root, @Nullable Node xNode, @Nullable Node zNode) {
            if (zNode == null || xNode == null || zNode.y > root.y || xNode.y > root.y) {
                return false;
            }

            if (xNode.type == PathType.WALKABLE_DOOR || zNode.type == PathType.WALKABLE_DOOR) {
                return false;
            }

            boolean fence = zNode.type == PathType.FENCE
                    && xNode.type == PathType.FENCE
                    && this.capabilities.width() < 0.5D;
            return (zNode.y < root.y || zNode.costMalus >= 0.0F || fence)
                    && (xNode.y < root.y || xNode.costMalus >= 0.0F || fence);
        }

        private boolean isDiagonalValid(@Nullable Node node) {
            return node != null
                    && !node.closed
                    && node.type != PathType.WALKABLE_DOOR
                    && node.costMalus >= 0.0F;
        }

        private static boolean doesBlockHavePartialCollision(PathType type) {
            return type == PathType.FENCE
                    || type == PathType.DOOR_WOOD_CLOSED
                    || type == PathType.DOOR_IRON_CLOSED;
        }

        private @Nullable Node findAcceptedNode(
                int x,
                int y,
                int z,
                int verticalDeltaLimit,
                double nodeFloorLevel,
                Direction direction,
                PathType sourceType) {
            if (!this.snapshot.contains(x, y, z)) {
                return null;
            }

            if (!this.allowed(x, y, z)) {
                return null;
            }

            double floorLevel = this.floorLevel(x, y, z);
            if (floorLevel - nodeFloorLevel > this.capabilities.maxJumpHeight()) {
                return null;
            }

            PathType type = this.cachedType(x, y, z);
            float malus = this.capabilities.malus(type);
            Node node = malus >= 0.0F ? this.getNodeAndUpdateCostToMax(x, y, z, type, malus) : null;
            if (doesBlockHavePartialCollision(sourceType)
                    && node != null
                    && node.costMalus >= 0.0F
                    && !this.canReachWithoutCollision(node)) {
                node = null;
            }

            if (type == PathType.WALKABLE) {
                return node;
            }

            if ((node == null || node.costMalus < 0.0F)
                    && verticalDeltaLimit > 0
                    && (type != PathType.FENCE || this.capabilities.canWalkOverFences())
                    && type != PathType.UNPASSABLE_RAIL
                    && type != PathType.TRAPDOOR
                    && type != PathType.POWDER_SNOW) {
                return this.tryJumpOn(x, y, z, verticalDeltaLimit - 1, nodeFloorLevel, direction, sourceType);
            }

            if (type == PathType.WATER && !this.capabilities.canFloat()) {
                return this.tryFindFirstNonWaterBelow(x, y, z, node);
            }

            if (type == PathType.OPEN) {
                return this.tryFindFirstGroundNodeBelow(x, y, z);
            }

            if (doesBlockHavePartialCollision(type) && node == null) {
                return this.getClosedNode(x, y, z, type);
            }

            return node;
        }

        private @Nullable Node tryJumpOn(
                int x,
                int y,
                int z,
                int verticalDeltaLimit,
                double nodeFloorLevel,
                Direction direction,
                PathType type) {
            Node node = this.findAcceptedNode(
                    x,
                    y + 1,
                    z,
                    verticalDeltaLimit,
                    nodeFloorLevel,
                    direction,
                    type);
            if (node == null || this.capabilities.width() >= 1.0D) {
                return node;
            }

            if (node.type != PathType.OPEN && node.type != PathType.WALKABLE) {
                return node;
            }

            return this.canReachWithoutCollision(node) ? node : null;
        }

        private @Nullable Node tryFindFirstNonWaterBelow(int x, int y, int z, @Nullable Node node) {
            int cursorY = y - 1;
            while (cursorY > this.snapshot.worldMinY()) {
                PathType type = this.cachedType(x, cursorY, z);
                if (type != PathType.WATER) {
                    return node;
                }

                float malus = this.capabilities.malus(type);
                node = this.getNodeAndUpdateCostToMax(x, cursorY, z, type, malus);
                cursorY--;
            }

            return node;
        }

        private @Nullable Node tryFindFirstGroundNodeBelow(int x, int y, int z) {
            for (int cursorY = y - 1; cursorY >= this.snapshot.regionMinY(); cursorY--) {
                if (y - cursorY > this.capabilities.maxFallDistance()) {
                    return this.getBlockedNode(x, cursorY, z);
                }

                PathType type = this.cachedType(x, cursorY, z);
                float malus = this.capabilities.malus(type);
                if (type != PathType.OPEN) {
                    if (malus >= 0.0F) {
                        return this.getNodeAndUpdateCostToMax(x, cursorY, z, type, malus);
                    }

                    return this.getBlockedNode(x, cursorY, z);
                }
            }

            return this.getBlockedNode(x, y, z);
        }

        private Node getNodeAndUpdateCostToMax(int x, int y, int z, PathType type, float malus) {
            Node node = this.getOrCreateNode(x, y, z);
            node.type = type;
            node.costMalus = Math.max(node.costMalus, malus);
            return node;
        }

        private Node getBlockedNode(int x, int y, int z) {
            Node node = this.getOrCreateNode(x, y, z);
            node.type = PathType.BLOCKED;
            node.costMalus = -1.0F;
            return node;
        }

        private Node getClosedNode(int x, int y, int z, PathType type) {
            Node node = this.getOrCreateNode(x, y, z);
            node.closed = true;
            node.type = type;
            node.costMalus = type.getMalus();
            return node;
        }

        private Node getOrCreateNode(int x, int y, int z) {
            long key = BlockPos.asLong(x, y, z);
            Node node = this.nodes.get(key);
            if (node == null) {
                node = new Node(x, y, z);
                node.g = Float.MAX_VALUE;
                node.h = Float.MAX_VALUE;
                node.f = Float.MAX_VALUE;
                this.nodes.put(key, node);
            }

            return node;
        }

        private Node createNode(int x, int y, int z, PathType type) {
            Node node = this.getOrCreateNode(x, y, z);
            node.type = type;
            node.costMalus = this.capabilities.malus(type);
            return node;
        }

        private boolean canReachWithoutCollision(Node node) {
            return this.noCollisionAt(node.x + 0.5D, node.y, node.z + 0.5D);
        }

        private boolean noCollisionAt(double x, double y, double z) {
            double halfWidth = this.capabilities.width() / 2.0D;
            AABB box = new AABB(
                    x - halfWidth,
                    y,
                    z - halfWidth,
                    x + halfWidth,
                    y + this.capabilities.height(),
                    z + halfWidth);
            int minX = (int)Math.floor(box.minX);
            int maxX = (int)Math.floor(box.maxX);
            int minY = (int)Math.floor(box.minY);
            int maxY = (int)Math.floor(box.maxY);
            int minZ = (int)Math.floor(box.minZ);
            int maxZ = (int)Math.floor(box.maxZ);
            for (int blockY = minY; blockY <= maxY; blockY++) {
                for (int blockZ = minZ; blockZ <= maxZ; blockZ++) {
                    for (int blockX = minX; blockX <= maxX; blockX++) {
                        BlockPos pos = new BlockPos(blockX, blockY, blockZ);
                        if (!this.snapshot.contains(blockX, blockY, blockZ)) {
                            return false;
                        }

                        BlockState state = this.snapshot.getBlockState(pos);
                        if (state.isAir()) {
                            continue;
                        }

                        VoxelShape shape = state.getCollisionShape(
                                this.snapshot,
                                pos,
                                CollisionContext.empty());
                        if (shape.isEmpty()) {
                            continue;
                        }

                        for (AABB part : shape.toAabbs()) {
                            if (part.move(pos).intersects(box)) {
                                return false;
                            }
                        }
                    }
                }
            }

            return true;
        }

        private double floorLevel(int x, int y, int z) {
            if (this.capabilities.canFloat() && this.snapshot.getFluidState(x, y, z).is(FluidTags.WATER)) {
                return y + 0.5D;
            }

            BlockPos below = new BlockPos(x, y - 1, z);
            if (!this.snapshot.contains(x, y - 1, z)) {
                return y - 1.0D;
            }

            VoxelShape shape = this.snapshot.getBlockState(below).getCollisionShape(this.snapshot, below);
            return (y - 1) + (shape.isEmpty() ? 0.0D : shape.max(Direction.Axis.Y));
        }

        private PathType cachedType(int x, int y, int z) {
            return this.types.typeOfMob(x, y, z);
        }

        private boolean allowed(int x, int y, int z) {
            if (this.corridor != null
                    && !this.corridor.contains(BlockPos.asLong(
                    x >> COARSE_SHIFT,
                    y >> COARSE_SHIFT,
                    z >> COARSE_SHIFT))) {
                return false;
            }

            for (ContextConstraint constraint : this.constraints) {
                if (!constraint.allows(x + 0.5D, y, z + 0.5D)) {
                    return false;
                }
            }

            return true;
        }
    }

    private record QueueEntry(Node node, float f) {
    }

    /** Pure snapshot port of WalkNodeEvaluator's path-type selection. */
    private static final class TypeResolver {
        private final PathSnapshot snapshot;
        private final PathCapabilities capabilities;
        private final BlockPos startBlock;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private final Map<Long, PathType> cache = new HashMap<>();

        private TypeResolver(PathSnapshot snapshot, PathCapabilities capabilities, BlockPos startBlock) {
            this.snapshot = snapshot;
            this.capabilities = capabilities;
            this.startBlock = startBlock;
        }

        private PathType typeOfMob(int x, int y, int z) {
            return this.cache.computeIfAbsent(BlockPos.asLong(x, y, z), ignored -> this.computeTypeOfMob(x, y, z));
        }

        private PathType computeTypeOfMob(int x, int y, int z) {
            Set<PathType> types = this.typesWithinBoundingBox(x, y, z);
            if (types.contains(PathType.FENCE)) {
                return PathType.FENCE;
            }

            if (types.contains(PathType.UNPASSABLE_RAIL)) {
                return PathType.UNPASSABLE_RAIL;
            }

            PathType selected = PathType.BLOCKED;
            for (PathType type : types) {
                if (this.capabilities.malus(type) < 0.0F) {
                    return type;
                }

                if (this.capabilities.malus(type) >= this.capabilities.malus(selected)) {
                    selected = type;
                }
            }

            return this.capabilities.entityWidth() <= 1
                    && selected != PathType.OPEN
                    && this.capabilities.malus(selected) == 0.0F
                    && this.typeStatic(x, y, z) == PathType.OPEN
                    ? PathType.OPEN
                    : selected;
        }

        private Set<PathType> typesWithinBoundingBox(int x, int y, int z) {
            EnumSet<PathType> types = EnumSet.noneOf(PathType.class);
            for (int widthX = 0; widthX < this.capabilities.entityWidth(); widthX++) {
                for (int heightY = 0; heightY < this.capabilities.entityHeight(); heightY++) {
                    for (int depthZ = 0; depthZ < this.capabilities.entityDepth(); depthZ++) {
                        int bx = x + widthX;
                        int by = y + heightY;
                        int bz = z + depthZ;
                        PathType type = this.typeStatic(bx, by, bz);
                        boolean canPassDoors = this.capabilities.canPassDoors();
                        if (type == PathType.DOOR_WOOD_CLOSED
                                && this.capabilities.canOpenDoors()
                                && canPassDoors) {
                            type = PathType.WALKABLE_DOOR;
                        } else if (type == PathType.DOOR_OPEN && !canPassDoors) {
                            type = PathType.BLOCKED;
                        } else if (type == PathType.RAIL
                                && this.typeStatic(this.startBlock.getX(), this.startBlock.getY(), this.startBlock.getZ())
                                != PathType.RAIL
                                && this.typeStatic(
                                this.startBlock.getX(),
                                this.startBlock.getY() - 1,
                                this.startBlock.getZ()) != PathType.RAIL) {
                            type = PathType.UNPASSABLE_RAIL;
                        }

                        types.add(type);
                    }
                }
            }

            return types;
        }

        private PathType typeStatic(int x, int y, int z) {
            PathType type = this.rawType(x, y, z);
            if (type == PathType.OPEN && y >= this.snapshot.worldMinY() + 1) {
                return switch (this.rawType(x, y - 1, z)) {
                    case OPEN, WATER, LAVA, WALKABLE -> PathType.OPEN;
                    case DAMAGE_FIRE -> PathType.DAMAGE_FIRE;
                    case DAMAGE_OTHER -> PathType.DAMAGE_OTHER;
                    case STICKY_HONEY -> PathType.STICKY_HONEY;
                    case POWDER_SNOW -> PathType.DANGER_POWDER_SNOW;
                    case DAMAGE_CAUTIOUS -> PathType.DAMAGE_CAUTIOUS;
                    case TRAPDOOR -> PathType.DANGER_TRAPDOOR;
                    default -> this.checkNeighborBlocks(x, y, z, PathType.WALKABLE);
                };
            }

            return type;
        }

        private PathType checkNeighborBlocks(int x, int y, int z, PathType fallback) {
            for (int offsetX = -1; offsetX <= 1; offsetX++) {
                for (int offsetY = -1; offsetY <= 1; offsetY++) {
                    for (int offsetZ = -1; offsetZ <= 1; offsetZ++) {
                        if (offsetX == 0 && offsetZ == 0) {
                            continue;
                        }

                        PathType neighborType = this.rawType(x + offsetX, y + offsetY, z + offsetZ);
                        BlockState state = this.snapshot.getBlockState(x, y, z);
                        this.pos.set(x, y, z);
                        PathType blockType = state.getAdjacentBlockPathType(
                                this.snapshot,
                                this.pos,
                                null,
                                neighborType);
                        if (blockType != null) {
                            return blockType;
                        }

                        FluidState fluid = state.getFluidState();
                        PathType fluidType = fluid.getAdjacentBlockPathType(
                                this.snapshot,
                                this.pos,
                                null,
                                neighborType);
                        if (fluidType != null) {
                            return fluidType;
                        }

                        if (neighborType == PathType.DAMAGE_OTHER) {
                            return PathType.DANGER_OTHER;
                        }

                        if (neighborType == PathType.DAMAGE_FIRE || neighborType == PathType.LAVA) {
                            return PathType.DANGER_FIRE;
                        }

                        if (neighborType == PathType.WATER) {
                            return PathType.WATER_BORDER;
                        }

                        if (neighborType == PathType.DAMAGE_CAUTIOUS) {
                            return PathType.DAMAGE_CAUTIOUS;
                        }
                    }
                }
            }

            return fallback;
        }

        private PathType rawType(int x, int y, int z) {
            if (!this.snapshot.contains(x, y, z)) {
                return PathType.BLOCKED;
            }

            this.pos.set(x, y, z);
            BlockState state = this.snapshot.getBlockState(x, y, z);
            PathType type = state.getBlockPathType(this.snapshot, this.pos, null);
            if (type != null) {
                return type;
            }

            if (state.isAir()) {
                return PathType.OPEN;
            }

            if (state.is(BlockTags.TRAPDOORS)
                    || state.is(Blocks.LILY_PAD)
                    || state.is(Blocks.BIG_DRIPLEAF)) {
                return PathType.TRAPDOOR;
            }

            if (state.is(Blocks.POWDER_SNOW)) {
                return PathType.POWDER_SNOW;
            }

            if (state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)) {
                return PathType.DAMAGE_OTHER;
            }

            if (state.is(Blocks.HONEY_BLOCK)) {
                return PathType.STICKY_HONEY;
            }

            if (state.is(Blocks.COCOA)) {
                return PathType.COCOA;
            }

            if (state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)) {
                return PathType.DAMAGE_CAUTIOUS;
            }

            FluidState fluid = state.getFluidState();
            PathType nonLoggable = fluid.getBlockPathType(this.snapshot, this.pos, null, false);
            if (nonLoggable != null) {
                return nonLoggable;
            }

            if (fluid.is(FluidTags.LAVA)) {
                return PathType.LAVA;
            }

            if (isBurningBlock(state)) {
                return PathType.DAMAGE_FIRE;
            }

            if (state.getBlock() instanceof DoorBlock door) {
                if (state.getValue(DoorBlock.OPEN)) {
                    return PathType.DOOR_OPEN;
                }

                return door.type().canOpenByHand()
                        ? PathType.DOOR_WOOD_CLOSED
                        : PathType.DOOR_IRON_CLOSED;
            }

            if (state.getBlock() instanceof BaseRailBlock) {
                return PathType.RAIL;
            }

            if (state.getBlock() instanceof LeavesBlock) {
                return PathType.LEAVES;
            }

            if (!state.is(BlockTags.FENCES)
                    && !state.is(BlockTags.WALLS)
                    && (!(state.getBlock() instanceof FenceGateBlock game)
                    || state.getValue(FenceGateBlock.OPEN))) {
                if (!state.isPathfindable(PathComputationType.LAND)) {
                    return PathType.BLOCKED;
                }

                PathType loggable = fluid.getBlockPathType(this.snapshot, this.pos, null, true);
                if (loggable != null) {
                    return loggable;
                }

                return fluid.is(FluidTags.WATER) ? PathType.WATER : PathType.OPEN;
            }

            return PathType.FENCE;
        }

        private static boolean isBurningBlock(BlockState state) {
            return state.is(BlockTags.FIRE)
                    || state.is(Blocks.LAVA)
                    || state.is(Blocks.MAGMA_BLOCK)
                    || CampfireBlock.isLitCampfire(state)
                    || state.is(Blocks.LAVA_CAULDRON);
        }
    }
}
