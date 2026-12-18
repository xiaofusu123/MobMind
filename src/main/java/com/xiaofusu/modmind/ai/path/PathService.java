package com.xiaofusu.modmind.ai.path;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * PathService (Native backend). It only computes paths and returns a status;
 * it never moves the entity. Path following stays in vanilla PathNavigation.
 *
 * <p>The current vanilla backend cannot distinguish an exhausted search from
 * an unreachable destination, so a null path or a partial path that does not
 * reach the target ({@link Path#canReach()} false) is reported as UNREACHABLE.
 * NODE_BUDGET_EXHAUSTED remains part of the status contract for a future
 * layered backend. A per-agent request interval and exponential failure
 * backoff (20, 40, 80, 160, 320, 600 ticks) are applied here. A target
 * identity change resets the backoff because it is new information.</p>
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

    private static final int REQUEST_INTERVAL_TICKS = 10;
    private static final long INITIAL_BACKOFF_TICKS = 20L;
    private static final long MAX_BACKOFF_TICKS = 600L;
    private static final Map<Mob, RequestState> STATES = new WeakHashMap<>();

    private PathService() {
    }

    public static boolean ready(Mob mob, @Nullable UUID targetId) {
        RequestState state = STATES.get(mob);
        if (state == null || !Objects.equals(targetId, state.targetId)) {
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

        RequestState state = STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(targetId, state.targetId)) {
            state.targetId = targetId;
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
     * Record a stance attempt that ended without restoring line of sight.
     */
    public static void noteFailure(Mob mob, @Nullable UUID targetId) {
        RequestState state = STATES.computeIfAbsent(mob, ignored -> new RequestState());
        long now = mob.level().getGameTime();
        if (!Objects.equals(targetId, state.targetId)) {
            state.targetId = targetId;
            state.failureCount = 0;
        }

        state.failureCount++;
        state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
    }

    private static long backoffTicks(int failureCount) {
        int shift = Math.min(Math.max(failureCount - 1, 0), 5);
        return Math.min(MAX_BACKOFF_TICKS, INITIAL_BACKOFF_TICKS << shift);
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
        @Nullable UUID targetId;
        int failureCount;
        long nextAllowedGameTime;
    }
}
