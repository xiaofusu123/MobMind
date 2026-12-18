package com.xiaofusu.modmind.ai.path;

import java.util.List;
import java.util.Set;

import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Reverse path probe for ground navigation: starts a vanilla walk evaluator at
 * the candidate destination and checks whether it reaches the original start.
 * Non-standard evaluators report unsupported. See docs/architecture/mob-ai.md §7.6.
 */
public final class ReturnPathChecker {
    private static final float MIN_PATH_LENGTH = 16.0F;

    private ReturnPathChecker() {
    }

    /**
     * True when the mob's navigation uses the vanilla walking evaluator that
     * the reverse probe can reproduce.
     */
    public static boolean supported(@Nullable Mob mob) {
        if (mob == null || mob.level().isClientSide() || mob.getNavigation() == null) {
            return false;
        }

        return mob.getNavigation().getNodeEvaluator().getClass() == WalkNodeEvaluator.class;
    }

    /**
     * Checks whether a mob standing at {@code from} can find a path back to
     * {@code to} using its current movement abilities and navigation settings.
     */
    public static boolean canReturn(Mob mob, BlockPos from, BlockPos to, int accuracy) {
        if (!(mob.level() instanceof ServerLevel level) || !supported(mob) || mob.isRemoved()) {
            return false;
        }

        if (from.equals(to)) {
            return true;
        }

        if (!level.hasChunksAt(
                Math.min(from.getX(), to.getX()) - 1,
                Math.min(from.getZ(), to.getZ()) - 1,
                Math.max(from.getX(), to.getX()) + 1,
                Math.max(from.getZ(), to.getZ()) + 1)) {
            return false;
        }

        PathNavigation navigation = mob.getNavigation();
        NodeEvaluator source = navigation.getNodeEvaluator();
        if (source.getClass() != WalkNodeEvaluator.class) {
            return false;
        }

        float maxPathLength = Math.max(
                (float)mob.getAttributeValue(Attributes.FOLLOW_RANGE),
                MIN_PATH_LENGTH);
        int regionRadius = (int)(maxPathLength + 8.0F);
        BlockPos center = mob.blockPosition();
        PathNavigationRegion region = new PathNavigationRegion(
                level,
                center.offset(-regionRadius, -regionRadius, -regionRadius),
                center.offset(regionRadius, regionRadius, regionRadius));

        ReverseWalkEvaluator evaluator = new ReverseWalkEvaluator();
        evaluator.setCanPassDoors(source.canPassDoors());
        evaluator.setCanOpenDoors(source.canOpenDoors());
        evaluator.setCanFloat(source.canFloat());
        evaluator.setCanWalkOverFences(source.canWalkOverFences());
        evaluator.setStartPos(from);

        int maxVisitedNodes = Mth.floor(maxPathLength * 16.0F);
        PathFinder finder = new PathFinder(evaluator, maxVisitedNodes);
        Path reverse;
        try {
            reverse = finder.findPath(region, mob, Set.of(to), maxPathLength, accuracy, 1.0F);
        } catch (RuntimeException exception) {
            // An unproven return route is treated as non-returnable.
            return false;
        }

        if (reverse == null || !reverse.canReach()) {
            return false;
        }

        return pathWithinConstraints(mob, reverse);
    }

    private static boolean pathWithinConstraints(Mob mob, Path path) {
        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        if (constraints.isEmpty()) {
            return true;
        }

        for (int index = 0; index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            Vec3 center = new Vec3(node.x + 0.5D, node.y, node.z + 0.5D);
            for (ContextConstraint constraint : constraints) {
                if (!constraint.allows(center)) {
                    return false;
                }
            }
        }

        return true;
    }

    /** Walk evaluator with an overridden start block. */
    private static final class ReverseWalkEvaluator extends WalkNodeEvaluator {
        private BlockPos startPos;

        private void setStartPos(BlockPos startPos) {
            this.startPos = startPos;
        }

        @Override
        public Node getStart() {
            return this.getStartNode(this.startPos);
        }
    }
}
