package com.xiaofusu.modmind.ai.path;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.context.EventContext;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jspecify.annotations.Nullable;

/**
 * Layered/async ground path service.
 *
 * <p>Requests are queued from the entity AI tick, snapshotted and dispatched
 * from {@code LevelTickEvent.Pre}, computed by a bounded worker pool, then
 * validated and consumed on the main thread. Native remains the default and
 * the fallback for unsupported navigation. See docs/architecture/mob-ai.md §7.</p>
 */
public final class LayeredPathService {
    public enum Purpose {
        ORDINARY,
        TARGET
    }

    private enum RequestStream {
        SAFE,
        NATIVE
    }

    public record Outcome(
            PathService.Status status,
            @Nullable Path path,
            boolean reachedTarget,
            int visitedNodes,
            boolean cacheHit,
            PathService.@Nullable SafeProbe safeProbe) {
        public Outcome(
                PathService.Status status,
                @Nullable Path path,
                boolean reachedTarget,
                int visitedNodes,
                boolean cacheHit) {
            this(status, path, reachedTarget, visitedNodes, cacheHit, null);
        }

        public boolean success() {
            return this.status == PathService.Status.SUCCESS && this.path != null;
        }
    }

    private static final long REQUEST_INTERVAL_TICKS = 10L;
    private static final long INITIAL_BACKOFF_TICKS = 20L;
    private static final long MAX_BACKOFF_TICKS = 600L;
    private static final long INITIAL_BUDGET_BACKOFF_TICKS = 5L;
    private static final long MAX_BUDGET_BACKOFF_TICKS = 600L;
    private static final long STALE_FALLBACK_TICKS = 600L;
    private static final long MAX_QUEUE_TICKS = 20L;
    private static final int RESULT_CACHE_TTL_TICKS = 600;
    private static final Map<ServerLevel, LevelState> LEVELS = new WeakHashMap<>();
    private static final ResultCache CACHE = new ResultCache();
    private static volatile ExecutorService executor;
    private static volatile String parsedTypesRaw = "";
    private static volatile java.util.Set<String> parsedTypes = java.util.Set.of();

    private LayeredPathService() {
    }

    public static boolean eligible(Mob mob) {
        if (!MobMindConfig.ENABLE_LAYERED_PATHFINDING.getAsBoolean()
                || mob.isRemoved()
                || !(mob.level() instanceof ServerLevel)) {
            return false;
        }

        if (!(mob.getNavigation() instanceof GroundPathNavigation)
                || mob.getNavigation().getNodeEvaluator().getClass() != WalkNodeEvaluator.class) {
            return false;
        }

        MobProfile profile = MobProfiles.get(mob.getType());
        if (profile == null || profile.preferredPathBackend(mob) != PathBackend.LAYERED) {
            return false;
        }

        String raw = MobMindConfig.LAYERED_PATHFINDING_TYPES.get();
        if (!raw.equals(parsedTypesRaw)) {
            java.util.Set<String> parsed = new java.util.HashSet<>();
            for (String part : raw.split(",")) {
                String trimmed = part.trim().toLowerCase(java.util.Locale.ROOT);
                if (!trimmed.isEmpty()) {
                    parsed.add(trimmed);
                }
            }

            parsedTypes = java.util.Set.copyOf(parsed);
            parsedTypesRaw = raw;
        }

        return parsedTypes.isEmpty()
                || parsedTypes.contains(EntityType.getKey(mob.getType()).toString());
    }

    public static boolean hasCachedResults() {
        return !CACHE.isEmpty();
    }

    /**
     * Main-thread request entry. Returns null while the request is queued or
     * running; a non-null outcome is ready for the caller to classify/install.
     */
    public static @Nullable Outcome request(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key) {
        return request(mob, x, y, z, tolerance, purpose, key, PathEpoch.NONE);
    }

    public static @Nullable Outcome request(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            PathEpoch epoch) {
        return request(mob, x, y, z, tolerance, purpose, key, epoch, null);
    }

    public static @Nullable Outcome request(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            PathEpoch epoch,
            @Nullable UUID targetId) {
        return requestInternal(
                mob,
                x,
                y,
                z,
                tolerance,
                purpose,
                key,
                epoch,
                targetId,
                RequestStream.SAFE,
                false,
                1.0D,
                null);
    }

    public static @Nullable Outcome requestNative(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            @Nullable UUID targetId) {
        return requestInternal(
                mob,
                x,
                y,
                z,
                tolerance,
                purpose,
                key,
                PathEpoch.NONE,
                targetId,
                RequestStream.NATIVE,
                false,
                1.0D,
                null);
    }

    static @Nullable Outcome requestForMovement(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            PathEpoch epoch,
            @Nullable UUID targetId,
            double speed,
            SafeMovement.@Nullable TargetPolicy targetPolicy) {
        return requestInternal(
                mob,
                x,
                y,
                z,
                tolerance,
                purpose,
                key,
                epoch,
                targetId,
                RequestStream.SAFE,
                true,
                speed,
                targetPolicy);
    }

    private static @Nullable Outcome requestInternal(
            Mob mob,
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            PathEpoch epoch,
            @Nullable UUID targetId,
            RequestStream stream,
            boolean installViaSafeMovement,
            double speed,
            SafeMovement.@Nullable TargetPolicy targetPolicy) {
        if (!eligible(mob)) {
            cancel(mob);
            return new Outcome(PathService.Status.UNSUPPORTED, null, false, 0, false);
        }

        ServerLevel level = (ServerLevel)mob.level();
        LayeredPathMetrics.request();
        LevelState levelState = levelState(level);
        AgentState state = levelState.agent(mob, stream);
        long now = level.getGameTime();
        if (!Objects.equals(state.key, key) || !Objects.equals(state.epoch, epoch)) {
            boolean preInstalled = state.preInstalled;
            cancelState(levelState, state);
            if (preInstalled) {
                mob.getNavigation().stop();
            }

            state.key = key;
            state.epoch = epoch;
            state.failureCount = 0;
            state.budgetFailureCount = 0;
            state.nextAllowedGameTime = now;
        }

        if (state.ready != null) {
            Outcome ready = state.ready;
            PendingRequest readyPending = state.readyPending;
            boolean preInstalled = state.preInstalled;
            state.preInstalled = false;
            state.ready = null;
            state.readyPending = null;
            state.phase = Phase.IDLE;
            if (readyPending != null && !isCurrent(level, readyPending, state, now)) {
                if (preInstalled) {
                    mob.getNavigation().stop();
                }

                state.failureCount = 0;
                state.budgetFailureCount = 0;
                state.nextAllowedGameTime = now;
                return new Outcome(PathService.Status.STALE, null, false, 0, false);
            }

            return ready;
        }

        if (state.phase == Phase.QUEUED || state.phase == Phase.RUNNING) {
            return null;
        }

        if (now < state.nextAllowedGameTime) {
            return new Outcome(PathService.Status.CANCELLED, null, false, 0, false);
        }

        if (!(mob.onGround() || mob.isInLiquid() || mob.isPassenger())) {
            return new Outcome(PathService.Status.CANCELLED, null, false, 0, false);
        }

        if (targetId != null
                && !targetCurrent(level, targetId, x, y, z, Math.max(1.0D, tolerance))) {
            return new Outcome(PathService.Status.STALE, null, false, 0, false);
        }

        PathCapabilities capabilities = PathCapabilities.capture(mob);
        if (capabilities == null) {
            return new Outcome(PathService.Status.UNSUPPORTED, null, false, 0, false);
        }

        long constraintSignature = constraintSignature(ContextService.constraintsFor(mob));
        long contextSignature = contextSignature(mob);
        CacheKey cacheKey = new CacheKey(
                level.dimension(),
                BlockPos.containing(mob.getX(), mob.getY(), mob.getZ()),
                BlockPos.containing(x, y, z),
                tolerance,
                purpose,
                capabilities.signature(),
                constraintSignature,
                contextSignature,
                epoch);
        Outcome cached = CACHE.lookup(level, cacheKey, now, level.getGameTime());
        if (cached != null) {
            LayeredPathMetrics.cacheHit();
            applyBackoff(state, cached.status(), now);
            return new Outcome(cached.status(), cached.path(), cached.reachedTarget(), cached.visitedNodes(), true);
        }

        RequestSpec spec = new RequestSpec(
                x,
                y,
                z,
                tolerance,
                purpose,
                key,
                epoch,
                targetId,
                stream,
                installViaSafeMovement,
                speed,
                targetPolicy);
        long requestId = ++state.requestId;
        PendingRequest pending = new PendingRequest(requestId, mob, level, spec);
        state.pending = pending;
        state.phase = Phase.QUEUED;
        state.queuedAtGameTime = now;
        pending.queuedAtGameTime = now;
        levelState.queue.add(pending);
        return null;
    }

    public static void onLevelTick(ServerLevel level) {
        LevelState state = levelState(level);
        long now = level.getGameTime();
        processCompletions(level, state, now);
        dispatch(level, state, now);
    }

    public static void onLevelUnload(ServerLevel level) {
        LevelState state;
        synchronized (LEVELS) {
            state = LEVELS.remove(level);
        }

        if (state != null) {
            for (AgentState agent : state.safeAgents.values()) {
                cancelState(state, agent);
            }
            for (AgentState agent : state.nativeAgents.values()) {
                cancelState(state, agent);
            }
            state.queue.clear();
        }

        CACHE.invalidateLevel(level.dimension());
    }

    public static void onMobLeave(Mob mob) {
        ServerLevel level = mob.level() instanceof ServerLevel serverLevel ? serverLevel : null;
        if (level == null) {
            return;
        }

        LevelState state = levelStateOrNull(level);
        if (state == null) {
            return;
        }
        for (AgentState agent : state.remove(mob)) {
            cancelState(state, agent);
        }
    }

    public static void cancel(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }

        LevelState state = levelStateOrNull(level);
        if (state == null) {
            return;
        }

        for (AgentState agent : state.find(mob)) {
            cancelState(state, agent);
        }
    }

    public static boolean pending(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        LevelState state = levelStateOrNull(level);
        if (state == null) {
            return false;
        }

        for (AgentState agent : state.find(mob)) {
            if (agent.phase == Phase.QUEUED || agent.phase == Phase.RUNNING) {
                return true;
            }
        }
        return false;
    }

    private static void dispatch(ServerLevel level, LevelState state, long now) {
        if (!MobMindConfig.ENABLE_LAYERED_PATHFINDING.getAsBoolean()) {
            state.queue.clear();
            for (AgentState agent : state.allAgents()) {
                if (agent.pending != null) {
                    cancelState(state, agent);
                }

                if (agent.phase == Phase.QUEUED) {
                    agent.phase = Phase.IDLE;
                }
            }

            return;
        }

        int maxInFlight = MobMindConfig.LAYERED_MAX_IN_FLIGHT_PER_LEVEL.getAsInt();
        int maxDispatch = MobMindConfig.LAYERED_MAX_DISPATCH_PER_TICK.getAsInt();
        int dispatched = 0;
        Iterator<PendingRequest> iterator = state.queue.iterator();
        while (iterator.hasNext()) {
            PendingRequest pending = iterator.next();
            iterator.remove();
            AgentState agent = state.find(pending.mob, pending.spec.stream());
            if (agent == null
                    || agent.pending != pending
                    || agent.requestId != pending.id
                    || agent.phase != Phase.QUEUED) {
                continue;
            }

            if (now - pending.queuedAtGameTime > MAX_QUEUE_TICKS) {
                completeInternal(level, state, agent, pending, new Outcome(
                        PathService.Status.STALE,
                        null,
                        false,
                        0,
                        false));
                continue;
            }

            if (dispatched >= maxDispatch || state.inFlight >= maxInFlight) {
                state.queue.add(0, pending);
                break;
            }

            if (!eligible(pending.mob)
                    || pending.mob.isRemoved()
                    || pending.mob.level() != level) {
                completeInternal(level, state, agent, pending, new Outcome(
                        PathService.Status.STALE,
                        null,
                        false,
                        0,
                        false));
                continue;
            }

            PathCapabilities capabilities = PathCapabilities.capture(pending.mob);
            if (capabilities == null) {
                completeInternal(level, state, agent, pending, new Outcome(
                        PathService.Status.UNSUPPORTED,
                        null,
                        false,
                        0,
                        false));
                continue;
            }

            int radius = (int)Math.ceil(Math.max(capabilities.followRange(), 16.0F));
            long snapshotStart = System.nanoTime();
            PathSnapshot snapshot = PathSnapshotCache.capture(
                    level,
                    BlockPos.containing(pending.mob.getX(), pending.mob.getY(), pending.mob.getZ()),
                    radius,
                    MobMindConfig.LAYERED_VERTICAL_RADIUS.getAsInt(),
                    capabilities.avoidSun());
            LayeredPathMetrics.snapshot(System.nanoTime() - snapshotStart);
            if (snapshot == null) {
                completeInternal(level, state, agent, pending, new Outcome(
                        PathService.Status.UNSUPPORTED,
                        null,
                        false,
                        0,
                        false));
                continue;
            }

            BlockPos target = BlockPos.containing(
                    pending.spec.x,
                    pending.spec.y,
                    pending.spec.z);
            if (!snapshot.contains(target.getX(), target.getY(), target.getZ())) {
                completeInternal(level, state, agent, pending, new Outcome(
                        PathService.Status.UNSUPPORTED,
                        null,
                        false,
                        0,
                        false));
                continue;
            }

            Map<Long, Long> versions = ChunkVersions.capture(
                    level,
                    snapshot.minChunkX(),
                    snapshot.maxChunkX(),
                    snapshot.minChunkZ(),
                    snapshot.maxChunkZ());
            List<ContextConstraint> constraints = List.copyOf(ContextService.constraintsFor(pending.mob));
            long constraintSignature = constraintSignature(constraints);
            long contextSignature = contextSignature(pending.mob);
            PendingRequest running = new PendingRequest(
                    pending.id,
                    pending.mob,
                    level,
                    pending.spec,
                    snapshot,
                    capabilities,
                    versions,
                    constraints,
                    constraintSignature,
                    contextSignature,
                    pending.mob.getX(),
                    pending.mob.getY(),
                    pending.mob.getZ(),
                    target);
            agent.pending = running;
            agent.phase = Phase.RUNNING;
            state.inFlight++;
            dispatched++;

            long deadline = System.nanoTime()
                    + (long)MobMindConfig.LAYERED_MAX_COMPUTE_MILLIS.getAsInt() * 1_000_000L;
            int maxVisited = MobMindConfig.LAYERED_MAX_VISITED_NODES.getAsInt();
            try {
                executor().submit(() -> {
                    long workerStart = System.nanoTime();
                    LayeredPathfinder.Outcome outcome;
                    try {
                        outcome = LayeredPathfinder.find(
                                snapshot,
                                capabilities,
                                running.startX,
                                running.startY,
                                running.startZ,
                                running.target,
                                running.spec.tolerance,
                                maxVisited,
                                deadline,
                                running.constraints);
                    } catch (Throwable throwable) {
                        MobMind.LOGGER.error("Layered path worker failed", throwable);
                        outcome = new LayeredPathfinder.Outcome(
                                PathService.Status.UNSUPPORTED,
                                null,
                                0,
                                false);
                    }

                    state.completions.add(new Completion(
                            running,
                            outcome,
                            System.nanoTime() - workerStart));
                });
                LayeredPathMetrics.submitted();
            } catch (RejectedExecutionException exception) {
                state.inFlight = Math.max(0, state.inFlight - 1);
                completeInternal(level, state, agent, running, new Outcome(
                        PathService.Status.UNSUPPORTED,
                        null,
                        false,
                        0,
                        false));
            }
        }
    }

    private static boolean isCurrent(
            ServerLevel level,
            PendingRequest pending,
            AgentState agent,
            long now) {
        if (pending.mob.isRemoved()
                || pending.mob.level() != level
                || !Objects.equals(agent.key, pending.spec.key)
                || pending.snapshot == null
                || pending.capabilities == null
                || pending.versions == null) {
            return false;
        }

        PathSnapshot snapshot = pending.snapshot;
        return PathSnapshotCache.chunksLoaded(level, snapshot)
                && ChunkVersions.matches(level, pending.versions)
                && now - snapshot.createdAtGameTime() <= STALE_FALLBACK_TICKS
                && pending.constraintSignature == constraintSignature(
                ContextService.constraintsFor(pending.mob))
                && pending.contextSignature == contextSignature(pending.mob)
                && (pending.spec.targetId == null
                || targetCurrent(
                level,
                pending.spec.targetId,
                pending.spec.x,
                pending.spec.y,
                pending.spec.z,
                Math.max(1.0D, pending.spec.tolerance)))
                && snapshot.borderMatches(
                level.getWorldBorder().getMinX(),
                level.getWorldBorder().getMaxX(),
                level.getWorldBorder().getMinZ(),
                level.getWorldBorder().getMaxZ());
    }

    private static boolean targetCurrent(
            ServerLevel level,
            UUID targetId,
            double x,
            double y,
            double z,
            double tolerance) {
        Entity entity = level.getEntity(targetId);
        if (!(entity instanceof LivingEntity living)
                || living.isRemoved()
                || !living.isAlive()
                || living.level() != level) {
            return false;
        }

        double dx = living.getX() - x;
        double dy = living.getY() - y;
        double dz = living.getZ() - z;
        return dx * dx + dy * dy + dz * dz <= tolerance * tolerance;
    }

    private static void processCompletions(ServerLevel level, LevelState state, long now) {
        int maxCommit = MobMindConfig.LAYERED_MAX_COMMIT_PER_TICK.getAsInt();
        int committed = 0;
        Completion completion;
        while (committed < maxCommit && (completion = state.completions.poll()) != null) {
            committed++;
            state.inFlight = Math.max(0, state.inFlight - 1);
            LayeredPathMetrics.completion(completion.workerNanos, completion.outcome.status());
            PendingRequest pending = completion.pending;
            AgentState agent = state.find(pending.mob, pending.spec.stream());
            if (agent == null
                    || agent.pending != pending
                    || agent.requestId != pending.id
                    || agent.phase != Phase.RUNNING) {
                continue;
            }

            agent.pending = null;
            agent.phase = Phase.IDLE;
            if (!isCurrent(level, pending, agent, now)) {
                LayeredPathMetrics.stale();
                agent.ready = new Outcome(PathService.Status.STALE, null, false, 0, false);
                agent.readyPending = null;
                agent.failureCount = 0;
                agent.budgetFailureCount = 0;
                agent.nextAllowedGameTime = now;
                continue;
            }

            LayeredPathfinder.Outcome outcome = completion.outcome;
            agent.ready = new Outcome(
                    outcome.status(),
                    outcome.path(),
                    outcome.reached(),
                    outcome.visited(),
                    false);
            agent.readyPending = pending;
            applyBackoff(agent, outcome.status(), now);
            if (pending.spec.installViaSafeMovement
                    && SafeMovement.enabled()
                    && ReturnPathChecker.supported(pending.mob)
                    && (outcome.status() == PathService.Status.SUCCESS
                    || outcome.status() == PathService.Status.UNREACHABLE
                    || outcome.status() == PathService.Status.NODE_BUDGET_EXHAUSTED)) {
                PathService.SafeProbe probe = PathService.classifyForward(
                        pending.mob,
                        outcome.path(),
                        pending.spec.tolerance);
                agent.ready = new Outcome(
                        outcome.status(),
                        outcome.path(),
                        outcome.reached(),
                        outcome.visited(),
                        false,
                        probe);
                PathService.SafeResult safe = new PathService.SafeResult(
                        outcome.status(),
                        probe.path(),
                        probe.forwardPath(),
                        probe.reachedTarget(),
                        probe.returnable(),
                        probe.safePrefix());
                boolean installed = false;
                if (pending.spec.targetId != null) {
                    Entity target = level.getEntity(pending.spec.targetId);
                    if (target instanceof LivingEntity living
                            && living.isAlive()
                            && living.level() == level) {
                        SafeMovement.TargetPolicy policy = pending.spec.targetPolicy == null
                                ? SafeMovement.TargetPolicy.melee()
                                : pending.spec.targetPolicy;
                        SafeMovement.TargetOutcome targetOutcome = SafeMovement.installTarget(
                                pending.mob,
                                living,
                                pending.spec.speed,
                                policy,
                                safe);
                        installed = targetOutcome == SafeMovement.TargetOutcome.SAFE_MOVE
                                || targetOutcome == SafeMovement.TargetOutcome.EDGE_MOVE
                                || targetOutcome == SafeMovement.TargetOutcome.ENTER_UNSAFE;
                    }
                } else {
                    installed = SafeMovement.installPoint(
                            pending.mob,
                            pending.spec.speed,
                            safe) == SafeMovement.PointOutcome.MOVED;
                }

                agent.preInstalled = installed;
            }
            if ((outcome.status() == PathService.Status.SUCCESS
                    || outcome.status() == PathService.Status.UNREACHABLE)
                    && pending.spec != null) {
                CacheKey cacheKey = new CacheKey(
                        level.dimension(),
                        BlockPos.containing(pending.startX, pending.startY, pending.startZ),
                        pending.target,
                        pending.spec.tolerance,
                        pending.spec.purpose,
                        pending.capabilities.signature(),
                        pending.constraintSignature,
                        pending.contextSignature,
                        pending.spec.epoch);
                CACHE.store(
                        level,
                        cacheKey,
                        outcome.status(),
                        outcome.path(),
                        outcome.reached(),
                        outcome.visited(),
                        pending.versions,
                        level.getGameTime());
                LayeredPathMetrics.cacheStore();
            }
        }
    }

    private static void completeInternal(
            ServerLevel level,
            LevelState state,
            AgentState agent,
            PendingRequest pending,
            Outcome outcome) {
        if (agent.pending == pending) {
            agent.pending = null;
        }

        agent.phase = Phase.READY;
        agent.ready = outcome;
        agent.readyPending = null;
        agent.preInstalled = false;
        applyBackoff(agent, outcome.status(), level.getGameTime());
    }

    private static void applyBackoff(AgentState state, PathService.Status status, long now) {
        switch (status) {
            case SUCCESS -> {
                state.failureCount = 0;
                state.budgetFailureCount = 0;
                state.nextAllowedGameTime = now + REQUEST_INTERVAL_TICKS;
            }
            case UNREACHABLE -> {
                state.failureCount++;
                state.nextAllowedGameTime = now + backoffTicks(state.failureCount);
            }
            case NODE_BUDGET_EXHAUSTED -> {
                state.budgetFailureCount++;
                state.nextAllowedGameTime = now + budgetBackoffTicks(state.budgetFailureCount);
            }
            default -> {
                state.failureCount = 0;
                state.budgetFailureCount = 0;
                state.nextAllowedGameTime = now;
            }
        }
    }

    private static long backoffTicks(int failureCount) {
        int shift = Math.min(Math.max(failureCount - 1, 0), 5);
        return Math.min(MAX_BACKOFF_TICKS, INITIAL_BACKOFF_TICKS << shift);
    }

    private static long budgetBackoffTicks(int failureCount) {
        int shift = Math.min(Math.max(failureCount - 1, 0), 5);
        return Math.min(MAX_BUDGET_BACKOFF_TICKS, INITIAL_BUDGET_BACKOFF_TICKS << shift);
    }

    private static long constraintSignature(List<ContextConstraint> constraints) {
        long hash = 1L;
        for (ContextConstraint constraint : constraints) {
            hash = 31L * hash + constraint.eventType().hashCode();
            hash = 31L * hash + Double.hashCode(constraint.center().x);
            hash = 31L * hash + Double.hashCode(constraint.center().y);
            hash = 31L * hash + Double.hashCode(constraint.center().z);
            hash = 31L * hash + Double.hashCode(constraint.radius());
        }

        return hash;
    }

    private static long contextSignature(Mob mob) {
        long hash = 7L;
        for (EventContext context : ContextService.contextsFor(mob)) {
            hash = 31L * hash + context.eventType().hashCode();
            hash = 31L * hash + context.epoch();
        }

        return hash;
    }

    private static void cancelState(LevelState state, AgentState agent) {
        if (agent.pending != null) {
            agent.pending = null;
        }

        agent.requestId++;
        if (agent.phase == Phase.READY || agent.phase == Phase.QUEUED || agent.phase == Phase.RUNNING) {
            agent.phase = Phase.IDLE;
        }

        agent.ready = null;
        agent.readyPending = null;
        agent.preInstalled = false;
    }

    private static ExecutorService executor() {
        ExecutorService current = executor;
        if (current != null) {
            return current;
        }

        synchronized (LayeredPathService.class) {
            current = executor;
            if (current == null) {
                int threads = MobMindConfig.LAYERED_WORKER_THREADS.getAsInt();
                AtomicInteger counter = new AtomicInteger();
                ThreadFactory factory = runnable -> {
                    Thread thread = new Thread(runnable, "MobMind-Path-" + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                };
                current = Executors.newFixedThreadPool(threads, factory);
                executor = current;
            }
        }

        return current;
    }

    private static LevelState levelState(ServerLevel level) {
        synchronized (LEVELS) {
            return LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        }
    }

    private static @Nullable LevelState levelStateOrNull(ServerLevel level) {
        synchronized (LEVELS) {
            return LEVELS.get(level);
        }
    }

    private enum Phase {
        IDLE,
        QUEUED,
        RUNNING,
        READY
    }

    private static final class AgentState {
        private long requestId;
        private @Nullable Object key;
        private PathEpoch epoch = PathEpoch.NONE;
        private Phase phase = Phase.IDLE;
        private @Nullable PendingRequest pending;
        private @Nullable Outcome ready;
        private @Nullable PendingRequest readyPending;
        private boolean preInstalled;
        private int failureCount;
        private int budgetFailureCount;
        private long nextAllowedGameTime;
        private long queuedAtGameTime;
    }

    private record RequestSpec(
            double x,
            double y,
            double z,
            int tolerance,
            Purpose purpose,
            @Nullable Object key,
            PathEpoch epoch,
            @Nullable UUID targetId,
            RequestStream stream,
            boolean installViaSafeMovement,
            double speed,
            SafeMovement.@Nullable TargetPolicy targetPolicy) {
    }

    private static final class PendingRequest {
        private final long id;
        private final Mob mob;
        private final ServerLevel level;
        private final RequestSpec spec;
        private @Nullable PathSnapshot snapshot;
        private @Nullable PathCapabilities capabilities;
        private @Nullable Map<Long, Long> versions;
        private @Nullable List<ContextConstraint> constraints;
        private long constraintSignature;
        private long contextSignature;
        private double startX;
        private double startY;
        private double startZ;
        private @Nullable BlockPos target;
        private long queuedAtGameTime;

        private PendingRequest(long id, Mob mob, ServerLevel level, RequestSpec spec) {
            this.id = id;
            this.mob = mob;
            this.level = level;
            this.spec = spec;
        }

        private PendingRequest(
                long id,
                Mob mob,
                ServerLevel level,
                RequestSpec spec,
                PathSnapshot snapshot,
                PathCapabilities capabilities,
                Map<Long, Long> versions,
                List<ContextConstraint> constraints,
                long constraintSignature,
                long contextSignature,
                double startX,
                double startY,
                double startZ,
                BlockPos target) {
            this.id = id;
            this.mob = mob;
            this.level = level;
            this.spec = spec;
            this.snapshot = snapshot;
            this.capabilities = capabilities;
            this.versions = versions;
            this.constraints = constraints;
            this.constraintSignature = constraintSignature;
            this.contextSignature = contextSignature;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.target = target;
        }
    }

    private record Completion(
            PendingRequest pending,
            LayeredPathfinder.Outcome outcome,
            long workerNanos) {
    }

    private static final class LevelState {
        private final Map<Mob, AgentState> safeAgents = new WeakHashMap<>();
        private final Map<Mob, AgentState> nativeAgents = new WeakHashMap<>();
        private final ArrayList<PendingRequest> queue = new ArrayList<>();
        private final ConcurrentLinkedQueue<Completion> completions = new ConcurrentLinkedQueue<>();
        private int inFlight;

        private Map<Mob, AgentState> agents(RequestStream stream) {
            return stream == RequestStream.NATIVE ? this.nativeAgents : this.safeAgents;
        }

        AgentState agent(Mob mob, RequestStream stream) {
            return this.agents(stream).computeIfAbsent(mob, ignored -> new AgentState());
        }

        @Nullable AgentState find(Mob mob, RequestStream stream) {
            return this.agents(stream).get(mob);
        }

        List<AgentState> find(Mob mob) {
            AgentState safe = this.safeAgents.get(mob);
            AgentState nativeAgent = this.nativeAgents.get(mob);
            if (safe == null) {
                return nativeAgent == null ? List.of() : List.of(nativeAgent);
            }
            return nativeAgent == null ? List.of(safe) : List.of(safe, nativeAgent);
        }

        List<AgentState> remove(Mob mob) {
            AgentState safe = this.safeAgents.remove(mob);
            AgentState nativeAgent = this.nativeAgents.remove(mob);
            if (safe == null) {
                return nativeAgent == null ? List.of() : List.of(nativeAgent);
            }
            return nativeAgent == null ? List.of(safe) : List.of(safe, nativeAgent);
        }

        List<AgentState> allAgents() {
            List<AgentState> agents = new ArrayList<>(this.safeAgents.size() + this.nativeAgents.size());
            agents.addAll(this.safeAgents.values());
            agents.addAll(this.nativeAgents.values());
            return agents;
        }
    }

    private record CacheKey(
            ResourceKey<Level> dimension,
            BlockPos start,
            BlockPos target,
            int tolerance,
            Purpose purpose,
            long capabilities,
            long constraints,
            long contexts,
            PathEpoch epoch) {
    }

    private static final class ResultCache {
        private final LinkedHashMap<CacheKey, CacheEntry> entries =
                new LinkedHashMap<>(64, 0.75F, true);

        private synchronized @Nullable Outcome lookup(
                ServerLevel level,
                CacheKey key,
                long now,
                long gameTime) {
            CacheEntry entry = this.entries.get(key);
            if (entry == null) {
                return null;
            }

            if (gameTime - entry.createdAtGameTime > RESULT_CACHE_TTL_TICKS
                    || !ChunkVersions.matches(level, entry.versions)) {
                this.entries.remove(key);
                return null;
            }

            return new Outcome(
                    entry.status,
                    copyPath(entry.path),
                    entry.reached,
                    entry.visitedNodes,
                    false);
        }

        private synchronized void store(
                ServerLevel level,
                CacheKey key,
                PathService.Status status,
                @Nullable Path path,
                boolean reached,
                int visitedNodes,
                Map<Long, Long> versions,
                long gameTime) {
            if (status != PathService.Status.SUCCESS && status != PathService.Status.UNREACHABLE) {
                return;
            }

            this.entries.put(
                    key,
                    new CacheEntry(
                            key.dimension,
                            status,
                            copyPath(path),
                            reached,
                            visitedNodes,
                            Map.copyOf(versions),
                            gameTime));
            int max = MobMindConfig.LAYERED_RESULT_CACHE_SIZE.getAsInt();
            while (this.entries.size() > max) {
                Iterator<CacheKey> iterator = this.entries.keySet().iterator();
                if (!iterator.hasNext()) {
                    return;
                }

                iterator.next();
                iterator.remove();
            }
        }

        private synchronized void invalidateLevel(ResourceKey<Level> dimension) {
            this.entries.entrySet().removeIf(entry -> entry.getValue().dimension.equals(dimension));
        }

        private synchronized boolean isEmpty() {
            return this.entries.isEmpty();
        }
    }

    private record CacheEntry(
            ResourceKey<Level> dimension,
            PathService.Status status,
            @Nullable Path path,
            boolean reached,
            int visitedNodes,
            Map<Long, Long> versions,
            long createdAtGameTime) {
    }

    private static @Nullable Path copyPath(@Nullable Path path) {
        if (path == null) {
            return null;
        }

        List<Node> nodes = new ArrayList<>(path.getNodeCount());
        for (int index = 0; index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            Node copy = new Node(node.x, node.y, node.z);
            copy.type = node.type;
            copy.costMalus = node.costMalus;
            copy.walkedDistance = node.walkedDistance;
            nodes.add(copy);
        }

        return new Path(nodes, path.getTarget(), path.canReach());
    }
}
