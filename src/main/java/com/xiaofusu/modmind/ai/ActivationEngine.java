package com.xiaofusu.modmind.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.path.LayeredPathService;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import org.jspecify.annotations.Nullable;

/**
 * Server-side owner of GoalSelector Brain activation. It performs activation,
 * release, Flag guarding, and lifecycle cleanup only at complete AI tick
 * boundaries. The exception is entity removal, where the host is detached
 * immediately so no stale takeover can outlive the entity.
 */
public final class ActivationEngine {
    private static final EnumSet<Goal.Flag> CONTROLLED_FLAGS =
            EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK, Goal.Flag.JUMP);
    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private ActivationEngine() {
    }

    public static void onMobJoin(ServerLevel level, Mob mob) {
        if (MobProfiles.get(mob.getType()) == null) {
            return;
        }

        levelState(level).candidates.add(mob);
    }

    public static void onMobLeave(ServerLevel level, Mob mob) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        state.candidates.remove(mob);
        BrainAgent agent = state.agents.get(mob);
        if (agent != null) {
            release(state, agent);
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        LevelState state = LEVELS.remove(level);
        if (state != null) {
            releaseAll(state);
            state.candidates.clear();
        }
    }

    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        if (!MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            releaseAll(state);
            return;
        }

        int radius = MobMindConfig.ACTIVATION_RADIUS.getAsInt();
        double activationSq = (double) radius * radius;
        double releaseSq = activationSq * 1.25D * 1.25D;

        List<BrainAgent> activeAgents = new ArrayList<>(state.agents.values());
        for (BrainAgent agent : activeAgents) {
            Mob mob = agent.mob;
            if (mob.isRemoved() || !mob.isAlive() || mob.level() != level || !hostPresent(agent)) {
                release(state, agent);
                continue;
            }

            boolean fullTick = isFullAiTick(mob);
            if (fullTick) {
                boolean release = agent.failed
                        || !isEligible(mob)
                        || nearestPlayerDistanceSq(level, mob) > releaseSq;
                if (!release) {
                    try {
                        release = agent.profile.shouldRelease(mob);
                    } catch (RuntimeException exception) {
                        agent.fail("release check", exception);
                        release = true;
                    }
                }

                if (!release) {
                    try {
                        release = !satisfiesContextConstraints(agent.profile, mob);
                    } catch (RuntimeException exception) {
                        agent.fail("context constraint check", exception);
                        release = true;
                    }
                }

                if (release) {
                    release(state, agent);
                    continue;
                }
            }

            enforceFlags(mob);
        }

        if (state.candidates.isEmpty()) {
            return;
        }

        List<Mob> ordered = new ArrayList<>(state.candidates.size());
        Iterator<Mob> iterator = state.candidates.iterator();
        while (iterator.hasNext()) {
            Mob mob = iterator.next();
            if (mob.isRemoved() || mob.level() != level) {
                iterator.remove();
                continue;
            }

            clearInvalidPlayerTarget(mob);
            if (nearestPlayerDistanceSq(level, mob) <= releaseSq) {
                ordered.add(mob);
            }
        }

        ordered.sort(Comparator
                .comparingDouble((Mob mob) -> nearestPlayerDistanceSq(level, mob))
                .thenComparingInt(Entity::getId));

        int cap = MobMindConfig.MAX_ACTIVE_AGENTS_PER_LEVEL.getAsInt();
        for (Mob mob : ordered) {
            if (state.agents.size() >= cap) {
                break;
            }

            if (state.agents.containsKey(mob) || !isEligible(mob)) {
                continue;
            }

            if (nearestPlayerDistanceSq(level, mob) > activationSq || !isFullAiTick(mob)) {
                continue;
            }

            MobProfile profile = MobProfiles.get(mob.getType());
            if (profile == null) {
                continue;
            }

            boolean canActivate;
            try {
                if (!satisfiesContextConstraints(profile, mob)) {
                    continue;
                }
                canActivate = profile.canActivate(mob);
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind activation check failed for {} ({})",
                        mob.getType(),
                        mob.getId(),
                        exception);
                continue;
            }

            if (!canActivate) {
                continue;
            }

            activate(state, mob, profile);
        }
    }

    private static void activate(LevelState state, Mob mob, MobProfile profile) {
        EnumSet<Goal.Flag> flagSnapshot = EnumSet.noneOf(Goal.Flag.class);
        flagSnapshot.addAll(mob.goalSelector.disabledFlags);
        boolean hadRunningControlGoal = mob.goalSelector.getAvailableGoals().stream()
                .anyMatch(goal -> goal.isRunning() && !Collections.disjoint(goal.getFlags(), CONTROLLED_FLAGS));
        LivingEntity targetSnapshot = mob.getTarget();

        List<MechanicsDriver> drivers;
        List<MovementOverlay> overlays;
        try {
            drivers = profile.createDrivers(mob);
            overlays = profile.createOverlays(mob);
        } catch (RuntimeException exception) {
            MobMind.LOGGER.error(
                    "MobMind failed to create drivers for {} ({})",
                    mob.getType(),
                    mob.getId(),
                    exception);
            return;
        }

        BrainHostGoal host = null;
        try {
            BrainAgent agent = new BrainAgent(
                    mob,
                    profile,
                    drivers,
                    overlays,
                    flagSnapshot,
                    hadRunningControlGoal,
                    targetSnapshot);
            host = new BrainHostGoal(agent);
            agent.host = host;
            mob.goalSelector.addGoal(0, host);
            state.agents.put(mob, agent);
            state.activeSnapshotDirty = true;
            agent.installMoveControlOverlay();
            enforceFlags(mob);
            MobMind.LOGGER.debug(
                    "MobMind activated {} ({}) with {} driver(s)",
                    mob.getType(),
                    mob.getId(),
                    drivers.size());
        } catch (RuntimeException exception) {
            if (host != null) {
                mob.goalSelector.removeGoal(host);
            }
            // Best effort: if the overlay wrapper was already installed, put
            // the original MoveControl back before giving up.
            BrainAgent failedAgent = state.agents.remove(mob);
            if (failedAgent != null) {
                failedAgent.restoreMoveControlOverlay();
            }
            MobMind.LOGGER.error(
                    "MobMind activation failed for {} ({})",
                    mob.getType(),
                    mob.getId(),
                    exception);
        }
    }

    private static void release(LevelState state, BrainAgent agent) {
        if (!agent.active) {
            return;
        }

        agent.active = false;
        state.agents.remove(agent.mob);
        state.activeSnapshotDirty = true;
        Mob mob = agent.mob;
        clearInvalidPlayerTarget(mob);

        LayeredPathService.cancel(mob);
        agent.stopDrivers();
        mob.goalSelector.removeGoal(agent.host);
        agent.restoreMoveControlOverlay();
        if (!mob.isPassenger()) {
            mob.getNavigation().stop();
        }
        restoreFlags(mob, agent.flagsSnapshot);
    }

    private static void releaseAll(LevelState state) {
        for (BrainAgent agent : new ArrayList<>(state.agents.values())) {
            release(state, agent);
        }
    }

    private static void enforceFlags(Mob mob) {
        mob.goalSelector.disableControlFlag(Goal.Flag.MOVE);
        mob.goalSelector.disableControlFlag(Goal.Flag.LOOK);
        mob.goalSelector.disableControlFlag(Goal.Flag.JUMP);
    }

    private static void restoreFlags(Mob mob, EnumSet<Goal.Flag> snapshot) {
        if (mob.isPassenger() || mob.isVehicle()) {
            // The mount relationship changed while the Brain was active. The
            // vanilla control rule is the only safe source for this state.
            boolean canMoveOrLook = !(mob.getControllingPassenger() instanceof Mob);
            boolean canJump = canMoveOrLook && !(mob.getVehicle() instanceof AbstractBoat);
            mob.goalSelector.setControlFlag(Goal.Flag.MOVE, canMoveOrLook);
            mob.goalSelector.setControlFlag(Goal.Flag.LOOK, canMoveOrLook);
            mob.goalSelector.setControlFlag(Goal.Flag.JUMP, canJump);
            return;
        }

        for (Goal.Flag flag : CONTROLLED_FLAGS) {
            mob.goalSelector.setControlFlag(flag, !snapshot.contains(flag));
        }
    }

    private static boolean hostPresent(BrainAgent agent) {
        for (WrappedGoal wrapped : agent.mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() == agent.host) {
                return true;
            }
        }

        return false;
    }

    private static boolean isEligible(@Nullable Mob mob) {
        if (mob == null
                || mob.isRemoved()
                || !mob.isAlive()
                || mob.isNoAi()
                || mob.isLeashed()
                || mob.isPassenger()
                || mob.isVehicle()) {
            return false;
        }

        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive() || target.isRemoved() || target.level() != mob.level()) {
            return false;
        }

        return !(target instanceof Player player && (player.isCreative() || player.isSpectator()));
    }

    /**
     * Drop a target that vanilla combat rules no longer allow. This does not
     * select or propagate a target; it only removes an invalid creative or
     * spectator player so restored/alerted targets cannot stay sticky.
     */
    private static void clearInvalidPlayerTarget(@Nullable Mob mob) {
        if (mob == null) {
            return;
        }

        LivingEntity target = mob.getTarget();
        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            mob.setTarget(null);
        }
    }

    private static boolean satisfiesContextConstraints(MobProfile profile, Mob mob) {
        if (ContextService.deniesBrainActivation(mob)) {
            return false;
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        if (constraints.isEmpty()) {
            return true;
        }

        return ContextService.withinConstraints(mob, constraints)
                && profile.supportsContextConstraints(mob, constraints);
    }

    /**
     * Full detail layer: within the configured full radius of the nearest
     * player. This is also used for leaders that do not currently have an
     * active Brain agent, so it intentionally does not require an agent entry.
     */
    public static boolean isFullDetail(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        int fullRadius = Math.min(
                MobMindConfig.FULL_DETAIL_RADIUS.getAsInt(),
                MobMindConfig.ACTIVATION_RADIUS.getAsInt());
        return nearestPlayerDistanceSq(level, mob) <= (double)fullRadius * fullRadius;
    }

    /**
     * Read-only snapshot of active agents in one level, used by Boids for
     * same-profile neighbor lookup instead of a world entity query.
     */
    public static List<Mob> activeMobs(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null || state.agents.isEmpty()) {
            return List.of();
        }

        if (state.activeSnapshotDirty) {
            state.activeSnapshot = List.copyOf(state.agents.keySet());
            state.activeSnapshotDirty = false;
        }
        return state.activeSnapshot;
    }

    /**
     * Read-only query used by narrow per-profile policies (for example the
     * Witch deterministic drink selection) that must know whether a Brain
     * currently owns the entity.
     */
    public static boolean isActive(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        LevelState state = LEVELS.get(level);
        return state != null && state.agents.containsKey(mob);
    }

    /**
     * Before the entity tick, Mob.serverAiStep uses the next tickCount. The
     * vanilla selector runs fully only when (tickCount + id) is even, or on the
     * very first two ticks.
     */
    private static boolean isFullAiTick(Mob mob) {
        int nextTickCount = mob.tickCount + 1;
        return nextTickCount <= 1 || ((nextTickCount + mob.getId()) & 1) == 0;
    }

    public static double nearestPlayerDistanceSq(ServerLevel level, Mob mob) {
        LevelState state = levelState(level);
        long now = level.getGameTime();
        if (state.distanceGameTime != now) {
            state.distanceGameTime = now;
            state.nearestPlayerDistances.clear();
        }

        Double cached = state.nearestPlayerDistances.get(mob);
        if (cached != null) {
            return cached;
        }

        double nearest = computeNearestPlayerDistanceSq(level, mob);
        state.nearestPlayerDistances.put(mob, nearest);
        return nearest;
    }

    private static double computeNearestPlayerDistanceSq(ServerLevel level, Mob mob) {
        double nearest = Double.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }

            nearest = Math.min(nearest, player.distanceToSqr(mob));
        }

        return nearest;
    }

    private static LevelState levelState(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new LevelState());
    }

    private static final class LevelState {
        final Set<Mob> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<Mob, BrainAgent> agents = new IdentityHashMap<>();
        final Map<Mob, Double> nearestPlayerDistances = new IdentityHashMap<>();
        long distanceGameTime = Long.MIN_VALUE;
        List<Mob> activeSnapshot = List.of();
        boolean activeSnapshotDirty = true;
    }
}
