package com.xiaofusu.modmind.ai.path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Safe movement policy on top of vanilla ground navigation.
 * Ordinary movement uses returnable paths; target chase prefers an attack
 * edge and only enters a non-returnable area when no edge exists.
 * See docs/architecture/optimization-directions.md.
 */
public final class SafeMovement {
    private static final double DEFAULT_MELEE_REACH = Math.sqrt(2.04F) - 0.6D;
    private static final double MIN_EDGE_RADIUS = 0.9D;
    private static final int EDGE_DIRECTIONS = 8;
    private static final int[] EDGE_VERTICAL_OFFSETS = {0, 1, -1, 2, -2, 3, -3};
    private static final int MAX_EDGE_PATH_PROBES = 10;
    private static final long EDGE_CACHE_TICKS = 40L;
    private static final Map<Mob, EdgeDecision> EDGE_CACHE = new WeakHashMap<>();

    public enum PointOutcome {
        MOVED,
        KEEP_CURRENT,
        UNSAFE,
        UNREACHABLE,
        UNSUPPORTED
    }

    public enum TargetOutcome {
        SAFE_MOVE,
        EDGE_MOVE,
        ENTER_UNSAFE,
        KEEP_CURRENT,
        NO_PATH,
        UNSUPPORTED
    }

    /**
     * How a target is attacked. {@code range}: vanilla attack radius for ranged
     * units; ignored for melee. A ranged check also requires line of sight.
     */
    public record TargetPolicy(double range, boolean ranged) {
        public static TargetPolicy melee() {
            return new TargetPolicy(0.0D, false);
        }

        public static TargetPolicy ranged(double range) {
            return new TargetPolicy(range, true);
        }
    }

    private record EdgeDecision(
            UUID targetId,
            BlockPos targetBlock,
            TargetPolicy policy,
            long expiresAtGameTime,
            @Nullable BlockPos edgePos) {
    }

    private record TargetKey(UUID id, PathEpoch epoch) {
    }

    private record PointKey(@Nullable Object key, PathEpoch epoch) {
    }

    private SafeMovement() {
    }

    public static void onMobLeave(Mob mob) {
        EDGE_CACHE.remove(mob);
    }

    public static boolean enabled() {
        return MobMindConfig.ENABLE_SAFE_MOVEMENT.getAsBoolean();
    }

    /**
     * Ordinary movement to a fixed point. Safe prefixes are accepted; a
     * complete path to a non-returnable destination is rejected with
     * {@link PointOutcome#UNSAFE}.
     */
    public static PointOutcome moveToPoint(
            Mob mob,
            double x,
            double y,
            double z,
            double speed,
            @Nullable Object key) {
        return moveToPoint(mob, x, y, z, speed, key, PathEpoch.NONE);
    }

    public static PointOutcome moveToPoint(
            Mob mob,
            double x,
            double y,
            double z,
            double speed,
            @Nullable Object key,
            PathEpoch epoch) {
        if (!enabled() || !ReturnPathChecker.supported(mob)) {
            return vanillaPoint(mob, x, y, z, speed);
        }

        PathEpoch effectiveEpoch = effectiveEpoch(mob, epoch);
        PathService.SafeResult result = PathService.requestSafeForMovement(
                mob,
                x,
                y,
                z,
                1,
                new PointKey(key, effectiveEpoch),
                LayeredPathService.Purpose.ORDINARY,
                effectiveEpoch,
                null,
                speed,
                null);
        if (result.status() == PathService.Status.UNSUPPORTED) {
            return vanillaPoint(mob, x, y, z, speed);
        }

        return installPoint(mob, speed, result);
    }

    static PointOutcome installPoint(
            Mob mob,
            double speed,
            PathService.SafeResult result) {
        if (result.status() == PathService.Status.CANCELLED
                || result.status() == PathService.Status.STALE) {
            return PointOutcome.KEEP_CURRENT;
        }

        if (result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED
                || result.status() == PathService.Status.UNREACHABLE) {
            if (result.path() == null) {
                return result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED
                        ? PointOutcome.KEEP_CURRENT
                        : PointOutcome.UNREACHABLE;
            }

            return mob.getNavigation().moveTo(result.path(), speed)
                    ? PointOutcome.MOVED
                    : PointOutcome.KEEP_CURRENT;
        }

        if (result.status() != PathService.Status.SUCCESS || result.path() == null) {
            return PointOutcome.UNREACHABLE;
        }

        if (result.reachedTarget() && !result.returnable()) {
            return PointOutcome.UNSAFE;
        }

        boolean moved = mob.getNavigation().moveTo(result.path(), speed);
        return moved ? PointOutcome.MOVED : PointOutcome.UNREACHABLE;
    }

    /**
     * Target chase with the documented edge-first/entry exception. The caller
     * keeps its own target; this method never clears or replaces it.
     */
    public static TargetOutcome moveToTarget(
            Mob mob,
            LivingEntity target,
            double speed,
            TargetPolicy policy) {
        return moveToTarget(mob, target, speed, policy, PathEpoch.NONE);
    }

    public static TargetOutcome moveToTarget(
            Mob mob,
            LivingEntity target,
            double speed,
            TargetPolicy policy,
            PathEpoch epoch) {
        if (!enabled() || !ReturnPathChecker.supported(mob)) {
            return mob.getNavigation().moveTo(target, speed)
                    ? TargetOutcome.UNSUPPORTED
                    : TargetOutcome.NO_PATH;
        }

        PathEpoch effectiveEpoch = effectiveEpoch(mob, epoch);
        PathService.SafeResult result = PathService.requestSafeForMovement(
                mob,
                target.getX(),
                target.getY(),
                target.getZ(),
                1,
                new TargetKey(target.getUUID(), effectiveEpoch),
                LayeredPathService.Purpose.TARGET,
                effectiveEpoch,
                target.getUUID(),
                speed,
                policy);
        if (result.status() == PathService.Status.UNSUPPORTED) {
            return mob.getNavigation().moveTo(target, speed)
                    ? TargetOutcome.UNSUPPORTED
                    : TargetOutcome.NO_PATH;
        }

        return installTarget(mob, target, speed, policy, result);
    }

    static TargetOutcome installTarget(
            Mob mob,
            LivingEntity target,
            double speed,
            TargetPolicy policy,
            PathService.SafeResult result) {
        if (result.status() == PathService.Status.CANCELLED
                || result.status() == PathService.Status.STALE) {
            return TargetOutcome.KEEP_CURRENT;
        }

        if (result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED
                || result.status() == PathService.Status.UNREACHABLE) {
            Path partial = result.forwardPath() != null ? result.forwardPath() : result.path();
            if (partial == null) {
                return result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED
                        ? TargetOutcome.KEEP_CURRENT
                        : TargetOutcome.NO_PATH;
            }

            if (!mob.getNavigation().moveTo(partial, speed)) {
                return TargetOutcome.KEEP_CURRENT;
            }

            boolean beyondSafePrefix = result.safePrefix()
                    && result.path() != null
                    && partial.getNodeCount() > result.path().getNodeCount();
            return beyondSafePrefix ? TargetOutcome.ENTER_UNSAFE : TargetOutcome.SAFE_MOVE;
        }

        if (result.status() != PathService.Status.SUCCESS) {
            BlockPos edge = edgePosition(mob, target, policy);
            return edge != null && moveToEdge(mob, edge, speed)
                    ? TargetOutcome.EDGE_MOVE
                    : TargetOutcome.NO_PATH;
        }

        if (result.reachedTarget() && result.returnable()) {
            boolean moved = mob.getNavigation().moveTo(result.path(), speed);
            return moved ? TargetOutcome.SAFE_MOVE : TargetOutcome.NO_PATH;
        }

        // Prefer an attack edge; otherwise chase along the reachable forward path.
        BlockPos edge = edgePosition(mob, target, policy);
        if (edge != null && moveToEdge(mob, edge, speed)) {
            return TargetOutcome.EDGE_MOVE;
        }

        Path chosen = result.forwardPath() != null ? result.forwardPath() : result.path();
        if (chosen == null) {
            return TargetOutcome.NO_PATH;
        }

        boolean moved = mob.getNavigation().moveTo(chosen, speed);
        if (!moved) {
            return TargetOutcome.NO_PATH;
        }

        if (result.reachedTarget()) {
            return TargetOutcome.ENTER_UNSAFE;
        }

        boolean extendedPastSafePrefix = result.safePrefix()
                && result.path() != null
                && chosen.getNodeCount() > result.path().getNodeCount();
        return extendedPastSafePrefix ? TargetOutcome.ENTER_UNSAFE : TargetOutcome.SAFE_MOVE;
    }

    private static PointOutcome vanillaPoint(
            Mob mob,
            double x,
            double y,
            double z,
            double speed) {
        boolean moved = mob.getNavigation().moveTo(x, y, z, speed);
        return moved ? PointOutcome.UNSUPPORTED : PointOutcome.UNREACHABLE;
    }

    private static PathEpoch effectiveEpoch(Mob mob, PathEpoch requested) {
        RaidRoleService.Role role = RaidRoleService.roleOf(mob);
        return requested.withRole(role == null ? 0 : role.epoch());
    }

    private static boolean moveToEdge(Mob mob, BlockPos edge, double speed) {
        PathService.SafeProbe probe = PathService.probeSafe(
                mob,
                edge.getX() + 0.5D,
                edge.getY(),
                edge.getZ() + 0.5D,
                1);
        if (!probe.completeAndSafe()) {
            return false;
        }

        return mob.getNavigation().moveTo(probe.path(), speed);
    }

    private static @Nullable BlockPos edgePosition(
            Mob mob,
            LivingEntity target,
            TargetPolicy policy) {
        long now = mob.level().getGameTime();
        UUID targetId = target.getUUID();
        BlockPos targetBlock = target.blockPosition();
        EdgeDecision cached = EDGE_CACHE.get(mob);
        if (cached != null
                && cached.targetId().equals(targetId)
                && cached.targetBlock().equals(targetBlock)
                && cached.policy().equals(policy)
                && now < cached.expiresAtGameTime()) {
            return cached.edgePos();
        }

        BlockPos edge = searchEdge(mob, target, policy);
        EDGE_CACHE.put(mob, new EdgeDecision(targetId, targetBlock, policy, now + EDGE_CACHE_TICKS, edge));
        return edge;
    }

    private static @Nullable BlockPos searchEdge(
            Mob mob,
            LivingEntity target,
            TargetPolicy policy) {
        List<Vec3> candidates = new ArrayList<>();
        for (double radius : edgeRadii(mob, target, policy)) {
            for (int vertical : EDGE_VERTICAL_OFFSETS) {
                for (int index = 0; index < EDGE_DIRECTIONS; index++) {
                    double angle = index * (Math.PI * 2.0D / EDGE_DIRECTIONS);
                    double x = target.getX() + Math.cos(angle) * radius;
                    double z = target.getZ() + Math.sin(angle) * radius;
                    double y = target.getY() + vertical;
                    Vec3 candidate = new Vec3(x, y, z);
                    if (!isStandable(mob, candidate) || !canAttackFrom(mob, target, candidate, policy)) {
                        continue;
                    }

                    candidates.add(candidate);
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(mob::distanceToSqr));
        int probes = 0;
        for (Vec3 candidate : candidates) {
            if (probes++ >= MAX_EDGE_PATH_PROBES) {
                break;
            }

            PathService.SafeProbe probe = PathService.probeSafe(
                    mob,
                    candidate.x,
                    candidate.y,
                    candidate.z,
                    1);
            if (probe.completeAndSafe()) {
                return BlockPos.containing(candidate.x, candidate.y, candidate.z);
            }
        }

        return null;
    }

    private static double[] edgeRadii(Mob mob, LivingEntity target, TargetPolicy policy) {
        if (policy.ranged()) {
            double range = Math.min(24.0D, policy.range());
            return new double[] {
                    MIN_EDGE_RADIUS,
                    3.0D,
                    Math.min(range, range * 0.6D),
                    Math.min(range, range * 0.85D)
            };
        }

        double reach = Math.max(MIN_EDGE_RADIUS, meleeReach(mob));
        return new double[] {reach * 0.9D, reach * 0.55D};
    }

    private static boolean isStandable(Mob mob, Vec3 candidate) {
        BlockPos feet = BlockPos.containing(candidate.x, candidate.y, candidate.z);
        if (mob.level().getBlockState(feet.below()).getCollisionShape(mob.level(), feet.below()).isEmpty()) {
            return false;
        }

        if (!ContextService.withinConstraints(mob, candidate)) {
            return false;
        }

        double halfWidth = mob.getBbWidth() / 2.0D;
        AABB box = new AABB(
                candidate.x - halfWidth,
                candidate.y,
                candidate.z - halfWidth,
                candidate.x + halfWidth,
                candidate.y + mob.getBbHeight(),
                candidate.z + halfWidth);
        return mob.level().noCollision(mob, box);
    }

    private static boolean canAttackFrom(
            Mob mob,
            LivingEntity target,
            Vec3 candidate,
            TargetPolicy policy) {
        if (!hasLineOfSight(mob, candidate, target)) {
            return false;
        }

        if (policy.ranged()) {
            double range = policy.range();
            return candidate.distanceToSqr(target.position()) <= range * range;
        }

        double reach = meleeReach(mob);
        double halfWidth = mob.getBbWidth() / 2.0D;
        AABB attackBox = new AABB(
                candidate.x - halfWidth - reach,
                candidate.y,
                candidate.z - halfWidth - reach,
                candidate.x + halfWidth + reach,
                candidate.y + mob.getBbHeight(),
                candidate.z + halfWidth + reach);
        return attackBox.intersects(target.getHitbox());
    }

    private static double meleeReach(Mob mob) {
        AttackRange attackRange = mob.getActiveItem().get(DataComponents.ATTACK_RANGE);
        return attackRange == null
                ? DEFAULT_MELEE_REACH
                : attackRange.effectiveMaxRange(mob);
    }

    private static boolean hasLineOfSight(Mob mob, Vec3 candidate, LivingEntity target) {
        Vec3 eye = new Vec3(candidate.x, candidate.y + mob.getEyeHeight(), candidate.z);
        Vec3 targetEye = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.5D, target.getZ());
        return mob.level()
                .clip(new ClipContext(
                        eye,
                        targetEye,
                        ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE,
                        mob))
                .getType()
                == HitResult.Type.MISS;
    }
}
