package com.xiaofusu.modmind.ai.path;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Path computation service (Native backend). It only returns paths/status and
 * never moves entities. requestNative keeps strict unreachable semantics;
 * requestSafe/probeSafe classify returnability and safe prefixes.
 * See docs/architecture/mob-ai.md §7.
 */
public final class PathService {
    public enum Status {
        SUCCESS,
        UNREACHABLE,
        NODE_BUDGET_EXHAUSTED,
        CANCELLED,
        STALE,
        UNSUPPORTED
    }

    public record Result(Status status, @Nullable Path path) {
        public boolean success() {
            return this.status == Status.SUCCESS && this.path != null;
        }
    }

    /**
     * Result of a safe request. {@code reachedTarget}: the forward path
     * reaches the requested destination. {@code returnable}: a reverse path
     * back to the original start position exists. {@code safePrefix}: the
     * returned path is only a shorter returnable prefix and does not reach the
     * destination.
     */
    public record SafeResult(
            Status status,
            @Nullable Path path,
            @Nullable Path forwardPath,
            boolean reachedTarget,
            boolean returnable,
            boolean safePrefix) {
        public boolean usable() {
            return this.status == Status.SUCCESS && this.path != null;
        }
    }

    /**
     * Stateless probe result used by edge-position search and tests.
     */
    public record SafeProbe(
            @Nullable Path path,
            @Nullable Path forwardPath,
            boolean reachedTarget,
            boolean returnable,
            boolean safePrefix) {
        public boolean completeAndSafe() {
            return this.path != null && this.reachedTarget && this.returnable;
        }
    }

    private static final int REQUEST_INTERVAL_TICKS = 10;
    private static final int MAX_SAFE_PREFIX_PROBES = 128;
    private static final long INITIAL_BACKOFF_TICKS = 20L;
    private static final long MAX_BACKOFF_TICKS = 600L;
    private static final Map<Mob, RequestState> STATES = new WeakHashMap<>();
    private static final Map<Mob, RequestState> SAFE_STATES = new WeakHashMap<>();

    private PathService() {
    }

    public static void onMobLeave(Mob mob) {
        STATES.remove(mob);
        SAFE_STATES.remove(mob);
    }

    public static boolean ready(Mob mob, @Nullable UUID targetId) {
        RequestState state = STATES.get(mob);
        if (state == null || !Objects.equals(targetId, state.expectedTargetId)) {
            return true;
        }

        return mob.level().getGameTime() >= state.nextAllowedGameTime;
    }

    public static Result requestNative(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable UUID targetId) {
        if (mob.isRemoved() || !(mob.level() instanceof net.minecraft.server.level.ServerLevel)) {
            return new Result(Status.UNSUPPORTED, null);
        }

        if (mob.getNavigation() == null) {
            return new Result(Status.UNSUPPORTED, null);
        }

        if (LayeredPathService.eligible(mob)) {
            LayeredPathService.Outcome layered = LayeredPathService.requestNative(
                    mob,
                    x,
                    y,
                    z,
                    tolerance,
                    LayeredPathService.Purpose.ORDINARY,
                    targetId,
                    targetId);
            if (layered == null) {
                return new Result(Status.CANCELLED, null);
            }

            if (layered.status() != Status.UNSUPPORTED) {
                return new Result(
                        layered.status(),
                        layered.status() == Status.SUCCESS ? layered.path() : null);
            }
        }

        RequestState state = STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(targetId, state.expectedTargetId)) {
            state.expectedTargetId = targetId;
            state.failureCount = 0;
            state.nextAllowedGameTime = now;
        }

        if (now < state.nextAllowedGameTime) {
            return new Result(Status.CANCELLED, null);
        }

        Path path = mob.getNavigation().createPath(x, y, z, tolerance);
        if (path == null || !path.canReach()) {
            state.failureCount++;
            state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            return new Result(Status.UNREACHABLE, null);
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        if (!constraints.isEmpty() && !pathWithinConstraints(path, constraints)) {
            state.failureCount++;
            state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            return new Result(Status.UNREACHABLE, null);
        }

        state.failureCount = 0;
        state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
        return new Result(Status.SUCCESS, path);
    }

    /**
     * Explicit Native path request to a block target. Used by custom fallbacks
     * (for example the raid approach range adjustment) that must stay on the
     * vanilla evaluator instead of the Layered backend.
     */
    public static Result requestNativeBlock(
            Mob mob,
            BlockPos target,
            int tolerance,
            @Nullable Object key) {
        if (mob.isRemoved() || !(mob.level() instanceof net.minecraft.server.level.ServerLevel)) {
            return new Result(Status.UNSUPPORTED, null);
        }

        if (mob.getNavigation() == null) {
            return new Result(Status.UNSUPPORTED, null);
        }

        RequestState state = STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(key, state.expectedTargetId)) {
            state.expectedTargetId = key;
            state.failureCount = 0;
            state.nextAllowedGameTime = now;
        }

        if (now < state.nextAllowedGameTime) {
            return new Result(Status.CANCELLED, null);
        }

        Path path = mob.getNavigation().createPath(target, tolerance);
        if (path == null || !path.canReach()) {
            state.failureCount++;
            state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            return new Result(Status.UNREACHABLE, null);
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        if (!constraints.isEmpty() && !pathWithinConstraints(path, constraints)) {
            state.failureCount++;
            state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            return new Result(Status.UNREACHABLE, null);
        }

        state.failureCount = 0;
        state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
        return new Result(Status.SUCCESS, path);
    }

    /**
     * Computes a path with the safe-movement classification, respecting the
     * per-agent request interval and failure backoff. When {@code bypassInterval}
     * is true the normal success interval is ignored, but failure backoff is
     * still honored.
     */
    public static SafeResult requestSafe(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            boolean bypassInterval) {
        return requestSafe(
                mob,
                x,
                y,
                z,
                tolerance,
                key,
                bypassInterval,
                LayeredPathService.Purpose.ORDINARY);
    }

    public static SafeResult requestSafe(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            boolean bypassInterval,
            LayeredPathService.Purpose purpose) {
        return requestSafe(mob, x, y, z, tolerance, key, bypassInterval, purpose, PathEpoch.NONE);
    }

    public static SafeResult requestSafe(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            boolean bypassInterval,
            LayeredPathService.Purpose purpose,
            PathEpoch epoch) {
        return requestSafe(mob, x, y, z, tolerance, key, bypassInterval, purpose, epoch, null);
    }

    public static SafeResult requestSafe(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            boolean bypassInterval,
            LayeredPathService.Purpose purpose,
            PathEpoch epoch,
            @Nullable UUID targetId) {
        return requestSafeInternal(
                mob,
                x,
                y,
                z,
                tolerance,
                key,
                bypassInterval,
                purpose,
                epoch,
                targetId,
                false,
                1.0D,
                null);
    }

    public static SafeResult requestSafeForMovement(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            LayeredPathService.Purpose purpose,
            PathEpoch epoch,
            @Nullable UUID targetId,
            double speed,
            SafeMovement.@Nullable TargetPolicy targetPolicy) {
        return requestSafeInternal(
                mob,
                x,
                y,
                z,
                tolerance,
                key,
                false,
                purpose,
                epoch,
                targetId,
                true,
                speed,
                targetPolicy);
    }

    private static SafeResult requestSafeInternal(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            @Nullable Object key,
            boolean bypassInterval,
            LayeredPathService.Purpose purpose,
            PathEpoch epoch,
            @Nullable UUID targetId,
            boolean installViaSafeMovement,
            double speed,
            SafeMovement.@Nullable TargetPolicy targetPolicy) {
        if (mob.isRemoved() || mob.level().isClientSide()) {
            return new SafeResult(Status.UNSUPPORTED, null, null, false, false, false);
        }

        if (!ReturnPathChecker.supported(mob)) {
            return new SafeResult(Status.UNSUPPORTED, null, null, false, false, false);
        }

        if (LayeredPathService.eligible(mob)) {
            LayeredPathService.Outcome layered = installViaSafeMovement
                    ? LayeredPathService.requestForMovement(
                    mob,
                    x,
                    y,
                    z,
                    tolerance,
                    purpose,
                    key,
                    epoch,
                    targetId,
                    speed,
                    targetPolicy)
                    : LayeredPathService.request(
                    mob,
                    x,
                    y,
                    z,
                    tolerance,
                    purpose,
                    key,
                    epoch,
                    targetId);
            if (layered == null) {
                return new SafeResult(Status.CANCELLED, null, null, false, false, false);
            }

            if (layered.status() != Status.UNSUPPORTED) {
                SafeProbe probe = layered.safeProbe();
                if (probe == null && (layered.status() == Status.SUCCESS
                        || layered.status() == Status.NODE_BUDGET_EXHAUSTED
                        || layered.status() == Status.UNREACHABLE)) {
                    probe = classifyForward(mob, layered.path(), tolerance);
                }
                if (probe != null) {
                    return new SafeResult(
                            layered.status(),
                            probe.path(),
                            probe.forwardPath(),
                            probe.reachedTarget(),
                            probe.returnable(),
                            probe.safePrefix());
                }

                return new SafeResult(
                        layered.status(),
                        layered.path(),
                        null,
                        layered.reachedTarget(),
                        false,
                        false);
            }
        }

        RequestState state = SAFE_STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(key, state.expectedTargetId)) {
            state.expectedTargetId = key;
            state.failureCount = 0;
            state.nextAllowedGameTime = now;
            state.failing = false;
        }

        if (now < state.nextAllowedGameTime && !(bypassInterval && !state.failing)) {
            return new SafeResult(Status.CANCELLED, null, null, false, false, false);
        }

        if (!canPathNow(mob)) {
            // Vanilla ground navigation cannot start a path while airborne;
            // this is transient, not an unreachable destination.
            return new SafeResult(Status.CANCELLED, null, null, false, false, false);
        }

        SafeProbe probe = probeSafe(mob, x, y, z, tolerance);
        if (probe.forwardPath() == null) {
            state.failureCount++;
            state.failing = true;
            state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            return new SafeResult(Status.UNREACHABLE, null, null, false, false, false);
        }

        if (probe.reachedTarget() && probe.returnable()) {
            state.failureCount = 0;
            state.failing = false;
            state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
            return new SafeResult(
                    Status.SUCCESS,
                    probe.path(),
                    probe.forwardPath(),
                    true,
                    true,
                    false);
        }

        if (probe.reachedTarget()) {
            state.failureCount = 0;
            state.failing = false;
            state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
            return new SafeResult(
                    Status.SUCCESS,
                    probe.path(),
                    probe.forwardPath(),
                    true,
                    false,
                    false);
        }

        // A partial forward path is usable as a safe prefix for ordinary
        // movement, and its raw forward part is available to target chase.
        state.failureCount = 0;
        state.failing = false;
        state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
        return new SafeResult(
                Status.SUCCESS,
                probe.path(),
                probe.forwardPath(),
                false,
                probe.returnable(),
                probe.safePrefix());
    }

    /**
     * Stateless safe probe. It never changes the request interval or backoff
     * state of either the classic or the safe request stream.
     */
    public static SafeProbe probeSafe(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance) {
        if (mob.isRemoved()
                || mob.level().isClientSide()
                || mob.getNavigation() == null
                || !ReturnPathChecker.supported(mob)) {
            return new SafeProbe(null, null, false, false, false);
        }

        Path forward = mob.getNavigation().createPath(x, y, z, tolerance);
        return classifyForward(mob, forward, tolerance);
    }

    /**
     * Classifies an already computed forward path with the same constraints,
     * returnability and safe-prefix rules as {@link #probeSafe}. Used by the
     * Layered backend so worker paths go through the identical safety policy.
     */
    public static SafeProbe classifyForward(
            Mob mob,
            @Nullable Path forward,
            int tolerance) {
        if (forward == null || forward.getNodeCount() <= 0) {
            return new SafeProbe(null, null, false, false, false);
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        int allowedNodes = allowedNodeCount(forward, constraints);
        if (allowedNodes <= 0) {
            return new SafeProbe(null, null, false, false, false);
        }

        Path effective = allowedNodes < forward.getNodeCount()
                ? truncate(forward, allowedNodes, false)
                : forward;
        boolean reached = forward.canReach() && allowedNodes >= forward.getNodeCount();
        BlockPos startPos = effective.getNode(0).asBlockPos();

        if (reached) {
            Node end = effective.getEndNode();
            boolean returnable = end != null
                    && ReturnPathChecker.canReturn(mob, end.asBlockPos(), startPos, tolerance);
            return new SafeProbe(effective, effective, true, returnable, false);
        }

        int prefixNodes = findReturnablePrefix(mob, effective, startPos, tolerance);
        if (prefixNodes <= 1) {
            return new SafeProbe(null, effective, false, false, false);
        }

        Path prefix = truncate(effective, prefixNodes, false);
        return new SafeProbe(prefix, effective, false, true, true);
    }

    /**
     * Record a stance attempt that ended without restoring line of sight.
     */
    public static void noteFailure(Mob mob, @Nullable UUID targetId) {
        RequestState state = STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(targetId, state.expectedTargetId)) {
            state.expectedTargetId = targetId;
            state.failureCount = 0;
        }

        state.failureCount++;
        state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
    }

    private static int findReturnablePrefix(
            Mob mob,
            Path path,
            BlockPos startPos,
            int tolerance) {
        int nodeCount = path.getNodeCount();
        int probes = 0;
        for (int index = nodeCount - 1; index >= 1 && probes < MAX_SAFE_PREFIX_PROBES; index--, probes++) {
            if (ReturnPathChecker.canReturn(mob, path.getNode(index).asBlockPos(), startPos, tolerance)) {
                return index + 1;
            }
        }

        return 0;
    }

    private static int allowedNodeCount(Path path, List<ContextConstraint> constraints) {
        if (constraints.isEmpty()) {
            return path.getNodeCount();
        }

        for (int index = 0; index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            Vec3 center = new Vec3(node.x + 0.5D, node.y, node.z + 0.5D);
            for (ContextConstraint constraint : constraints) {
                if (!constraint.allows(center)) {
                    return index;
                }
            }
        }

        return path.getNodeCount();
    }

    private static Path truncate(Path path, int nodeCount, boolean reached) {
        List<Node> nodes = new ArrayList<>(nodeCount);
        for (int index = 0; index < nodeCount; index++) {
            nodes.add(path.getNode(index));
        }

        return new Path(nodes, path.getTarget(), reached);
    }

    private static long backoffTicks(int failureCount) {
        int shift = Math.min(Math.max(failureCount - 1, 0), 5);
        return Math.min(MAX_BACKOFF_TICKS, INITIAL_BACKOFF_TICKS << shift);
    }

    private static boolean canPathNow(Mob mob) {
        return mob.onGround() || mob.isInLiquid() || mob.isPassenger();
    }

    private static boolean pathWithinConstraints(Path path, List<ContextConstraint> constraints) {
        for (int index = 0; index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            Vec3 nodeCenter = new Vec3(node.x + 0.5D, node.y, node.z + 0.5D);
            for (ContextConstraint constraint : constraints) {
                if (!constraint.allows(nodeCenter)) {
                    return false;
                }
            }
        }

        return true;
    }

    private static final class RequestState {
        @Nullable
        Object expectedTargetId;
        int failureCount;
        long nextAllowedGameTime;
        boolean failing;
    }
}
