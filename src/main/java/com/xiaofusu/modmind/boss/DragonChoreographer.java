package com.xiaofusu.modmind.boss;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhaseManager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * D-30: a narrow, server-side choreography layer for the vanilla EnderDragon.
 *
 * <p>Recipes are transient sub-states of the existing phases. Fireballs are
 * still created by the vanilla strafe phase, charge is still executed by the
 * vanilla charge phase, breath clouds use vanilla cloud parameters, and wing
 * damage still comes from the vanilla wing collision. No phase id, sync
 * field, NBT, attribute, damage value, cloud parameter or flight constant is
 * changed.</p>
 */
public final class DragonChoreographer {
    public enum Recipe {
        /** A: up to three discrete vanilla fireballs in one strafe window. */
        STRAFE_WINDOW,
        /** B: one opening fireball followed by an overflight with up to two breath clouds. */
        OVERFLIGHT,
        /** C: one opening fireball followed by the vanilla charging phase. */
        FIREBALL_CHARGE,
        /** D: one pass beside the target using vanilla flight and wing collision. */
        SWEEP
    }

    public static final int WINDOW_TIMEOUT_TICKS = 100;
    public static final int MAX_WINDOW_SHOTS = 3;
    public static final int MAX_SHOTS_PER_TARGET = 2;
    public static final int MAX_WINDOW_TARGETS = 3;
    private static final int OVERFLIGHT_TIMEOUT_TICKS = 200;
    private static final int SWEEP_TIMEOUT_TICKS = 140;
    private static final int MAX_OVERFLIGHT_CLOUDS = 2;
    private static final double OVERFLIGHT_FIRST_CLOUD_RANGE_SQR = 8.0D * 8.0D;
    private static final int OVERFLIGHT_CLOUD_SPACING_TICKS = 10;
    private static final double FIRE_RANGE_SQR = 64.0D * 64.0D;
    private static final double CHARGE_TARGET_RANGE_SQR = 150.0D * 150.0D;
    private static final double ROUTE_REACHED_SQR = 16.0D;

    private static final Map<EnderDragon, State> STATES = new WeakHashMap<>();

    private static final class State {
        EnderDragonPhase<?> lastPhase;
        final EnumSet<Recipe> usedInCycle = EnumSet.noneOf(Recipe.class);
        final LinkedHashSet<Integer> hurtPlayers = new LinkedHashSet<>();
        int mainTargetCursor;
        int recipeCursor;
        int stagedMainTargetId = -1;
        boolean stagedFromOpportunity;

        boolean windowActive;
        @Nullable Recipe recipe;
        int windowStartTick;
        int windowEndTick;
        int mainTargetId = -1;
        final int[] targetIds = new int[MAX_WINDOW_TARGETS];
        int targetCount;
        final java.util.HashMap<Integer, Integer> shotsPerTarget = new java.util.HashMap<>();
        int shotsFired;
        int targetCursor;

        boolean overflightStarted;
        int overflightClouds;
        int overflightStartTick;
        int overflightLastCloudTick;
        @Nullable Vec3 overflightDirection;

        @Nullable Path routePath;
        @Nullable Vec3 routeFinalPoint;
        @Nullable Vec3 routeWaypoint;
        boolean routeAtFinal;
    }

    private DragonChoreographer() {
    }

    private static boolean enabled() {
        return MobMindConfig.ENABLE_ENDER_DRAGON_BOSS_AI.getAsBoolean();
    }

    private static State state(EnderDragon dragon) {
        return STATES.computeIfAbsent(dragon, ignored -> new State());
    }

    /**
     * Main-target priority for a new strafe window: hurt response first, then
     * distance/rotation among currently legal players. Never used for the
     * internal target switch inside one window.
     */
    public static LivingEntity preferredMainTarget(EnderDragon dragon, LivingEntity original) {
        if (!enabled()) {
            return original;
        }
        State existing = STATES.get(dragon);
        if (existing != null && existing.windowActive
                && existing.recipe == Recipe.STRAFE_WINDOW
                && dragon.tickCount <= existing.windowEndTick) {
            return original;
        }
        State existingState = STATES.get(dragon);
        if (existingState != null && existingState.stagedMainTargetId >= 0
                && existingState.stagedFromOpportunity) {
            Entity staged = dragon.level().getEntity(existingState.stagedMainTargetId);
            if (staged instanceof LivingEntity stagedLiving
                    && isLegalPlayerTarget(dragon, stagedLiving)) {
                return stagedLiving;
            }
            existingState.stagedMainTargetId = -1;
            existingState.stagedFromOpportunity = false;
        }
        List<Player> candidates = legalPlayers(dragon);
        if (candidates.isEmpty()) {
            return original;
        }
        State state = state(dragon);
        LivingEntity chosen = null;
        if (!state.hurtPlayers.isEmpty()) {
            double nearest = Double.MAX_VALUE;
            for (Player player : candidates) {
                if (state.hurtPlayers.contains(player.getId())) {
                    double distance = player.distanceToSqr(dragon);
                    if (distance < nearest) {
                        nearest = distance;
                        chosen = player;
                    }
                }
            }
            // Hurt response is consumed by the next main-target selection.
            state.hurtPlayers.clear();
        }
        if (chosen == null) {
            candidates.sort(Comparator.comparingDouble((Player p) -> p.distanceToSqr(dragon))
                    .thenComparingInt(Entity::getId));
            chosen = candidates.get(Math.floorMod(state.mainTargetCursor++, candidates.size()));
        }
        state.stagedMainTargetId = chosen.getId();
        state.stagedFromOpportunity = false;
        return chosen;
    }

    /**
     * A completed holding path is the non-forced air opportunity for recipes
     * B/C/D. Recipe A still waits for the vanilla strafe opportunity.
     */
    public static void onHoldingOpportunity(EnderDragon dragon, int tick) {
        if (!enabled() || !(dragon.level() instanceof ServerLevel)) {
            return;
        }
        if (dragon.getPhaseManager().getCurrentPhase().getPhase()
                != EnderDragonPhase.HOLDING_PATTERN) {
            return;
        }
        State state = state(dragon);
        if (state.windowActive || state.recipe != null) {
            return;
        }
        Recipe[] order = Recipe.values();
        Recipe next = order[state.recipeCursor % order.length];
        if (next == Recipe.STRAFE_WINDOW) {
            return;
        }
        List<Player> eligible = new ArrayList<>();
        for (Player player : legalPlayers(dragon)) {
            if (next == Recipe.SWEEP) {
                eligible.add(player);
            } else if (player.distanceToSqr(dragon) <= FIRE_RANGE_SQR
                    && dragon.hasLineOfSight(player)) {
                eligible.add(player);
            }
        }
        if (eligible.isEmpty()) {
            return;
        }
        Player chosen = null;
        if (!state.hurtPlayers.isEmpty()) {
            double nearest = Double.MAX_VALUE;
            for (Player player : eligible) {
                if (state.hurtPlayers.contains(player.getId())) {
                    double distance = player.distanceToSqr(dragon);
                    if (distance < nearest) {
                        nearest = distance;
                        chosen = player;
                    }
                }
            }
            state.hurtPlayers.clear();
        }
        if (chosen == null) {
            eligible.sort(Comparator.comparingDouble((Player p) -> p.distanceToSqr(dragon))
                    .thenComparingInt(Entity::getId));
            chosen = eligible.get(Math.floorMod(state.mainTargetCursor++, eligible.size()));
        }
        state.stagedMainTargetId = chosen.getId();
        state.stagedFromOpportunity = true;
        EnderDragonPhaseManager manager = dragon.getPhaseManager();
        manager.setPhase(EnderDragonPhase.STRAFE_PLAYER);
        DragonStrafePlayerPhase phase = manager.getPhase(EnderDragonPhase.STRAFE_PLAYER);
        phase.setTarget(chosen);
    }

    /**
     * Called at the tail of DragonStrafePlayerPhase#setTarget. Initializes a
     * new window (or recipe D route); internal target changes of recipe A are
     * ignored.
     */
    public static void onStrafeTargetSet(EnderDragon dragon, LivingEntity target, int tick) {
        if (!enabled()) {
            return;
        }
        State state = state(dragon);
        if (state.windowActive && state.recipe == Recipe.STRAFE_WINDOW
                && tick <= state.windowEndTick) {
            return;
        }
        int staged = state.stagedMainTargetId;
        state.stagedMainTargetId = -1;
        clearWindow(state);
        LivingEntity main = target;
        if (staged >= 0) {
            Entity entity = dragon.level().getEntity(staged);
            if (entity instanceof LivingEntity stagedLiving && isLegalPlayerTarget(dragon, stagedLiving)) {
                main = stagedLiving;
            }
        }
        if (!(main instanceof Player) || !isLegalPlayerTarget(dragon, main)) {
            return;
        }
        Recipe recipe = chooseRecipe(dragon, state, main);
        state.usedInCycle.add(recipe);
        state.windowActive = true;
        state.recipe = recipe;
        state.windowStartTick = tick;
        state.windowEndTick = tick + (recipe == Recipe.SWEEP ? SWEEP_TIMEOUT_TICKS : WINDOW_TIMEOUT_TICKS);
        state.mainTargetId = main.getId();
        state.targetCount = 0;
        addWindowTarget(state, main);
        if (recipe == Recipe.STRAFE_WINDOW) {
            int mainId = main.getId();
            List<Player> extras = legalPlayers(dragon);
            extras.removeIf(player -> player.getId() == mainId
                    || player.distanceToSqr(dragon) > FIRE_RANGE_SQR
                    || !dragon.hasLineOfSight(player));
            extras.sort(Comparator.comparingDouble((Player p) -> p.distanceToSqr(dragon))
                    .thenComparingInt(Entity::getId));
            for (Player extra : extras) {
                if (state.targetCount >= MAX_WINDOW_TARGETS) {
                    break;
                }
                addWindowTarget(state, extra);
            }
        }
        state.shotsPerTarget.clear();
        state.shotsFired = 0;
        state.targetCursor = 0;
        state.overflightStarted = false;
        state.overflightClouds = 0;
        state.overflightStartTick = tick;
        state.overflightLastCloudTick = tick;
        state.overflightDirection = null;
        state.routePath = null;
        state.routeFinalPoint = null;
        state.routeWaypoint = null;
        state.routeAtFinal = false;
        if (recipe == Recipe.SWEEP) {
            buildSweepRoute(dragon, state, main);
        }
    }

    /**
     * HEAD hook for the vanilla strafe phase. Returns true when the whole
     * vanilla phase tick must be skipped because the choreography owns the
     * current recipe (sweep, overflight, timeout or disable cleanup).
     */
    public static boolean shouldHandleStrafeTick(
            EnderDragon dragon,
            ServerLevel level,
            LivingEntity attackTarget,
            int tick) {
        State state = STATES.get(dragon);
        if (!enabled()) {
            if (state != null && (state.windowActive || state.recipe != null)) {
                clearWindow(state);
                dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
                return true;
            }
            return false;
        }
        if (state == null || !state.windowActive || state.recipe == null) {
            return false;
        }
        if (tick > state.windowEndTick) {
            abortToHolding(dragon, state);
            return true;
        }
        switch (state.recipe) {
            case SWEEP -> {
                tickSweep(dragon, state, tick);
                return true;
            }
            case OVERFLIGHT -> {
                if (state.overflightStarted) {
                    tickOverflight(dragon, state, level, tick);
                    return true;
                }
            }
            default -> {
            }
        }
        if (attackTarget == null || !attackTarget.isAlive() || !dragon.canAttack(attackTarget)) {
            abortToHolding(dragon, state);
            return true;
        }
        return false;
    }

    /**
     * Called instead of the post-shot vanilla HOLDING transition. Returns
     * whether the mixin should invoke the original setPhase call.
     */
    public static boolean handleStrafeFire(
            EnderDragon dragon,
            DragonStrafePlayerPhase phase,
            @Nullable LivingEntity firedAt,
            EnderDragonPhaseManager manager,
            int tick) {
        State state = STATES.get(dragon);
        if (!enabled() || state == null || !state.windowActive || state.recipe == null) {
            return true;
        }
        Recipe recipe = state.recipe;
        int firedId = firedAt == null ? state.mainTargetId : firedAt.getId();
        switch (recipe) {
            case STRAFE_WINDOW -> {
                int targetShots = state.shotsPerTarget.getOrDefault(firedId, 0);
                if (targetShots >= MAX_SHOTS_PER_TARGET) {
                    clearWindow(state);
                    return true;
                }
                state.shotsFired++;
                state.shotsPerTarget.merge(firedId, 1, Integer::sum);
                if (state.shotsFired >= MAX_WINDOW_SHOTS || tick > state.windowEndTick) {
                    clearWindow(state);
                    return true;
                }
                LivingEntity next = nextWindowTarget(dragon, state);
                if (next == null) {
                    clearWindow(state);
                    return true;
                }
                state.mainTargetId = next.getId();
                phase.setTarget(next);
                return false;
            }
            case OVERFLIGHT -> {
                LivingEntity target = firedAt;
                if (target == null || !target.isAlive() || !dragon.canAttack(target)) {
                    clearWindow(state);
                    return true;
                }
                state.mainTargetId = target.getId();
                state.shotsFired = 1;
                state.overflightStarted = true;
                state.overflightClouds = 0;
                state.overflightStartTick = tick;
                state.overflightLastCloudTick = tick;
                state.overflightDirection = null;
                state.windowEndTick = tick + OVERFLIGHT_TIMEOUT_TICKS;
                buildOverflightRoute(dragon, state, target);
                return false;
            }
            case FIREBALL_CHARGE -> {
                if (firedAt == null || !firedAt.isAlive() || !dragon.canAttack(firedAt)
                        || firedAt.distanceToSqr(dragon) > CHARGE_TARGET_RANGE_SQR) {
                    clearWindow(state);
                    return true;
                }
                Vec3 chargeTarget = new Vec3(firedAt.getX(), firedAt.getY(), firedAt.getZ());
                clearWindow(state);
                manager.setPhase(EnderDragonPhase.CHARGING_PLAYER);
                manager.getPhase(EnderDragonPhase.CHARGING_PLAYER).setTarget(chargeTarget);
                return false;
            }
            default -> {
                clearWindow(state);
                return true;
            }
        }
    }

    /** Fly-target override for the two route-based recipes. */
    public static @Nullable Vec3 flyTargetOverride(EnderDragon dragon) {
        if (!enabled()) {
            return null;
        }
        State state = STATES.get(dragon);
        if (state == null || !state.windowActive || state.recipe == null) {
            return null;
        }
        if (state.recipe != Recipe.SWEEP
                && !(state.recipe == Recipe.OVERFLIGHT && state.overflightStarted)) {
            return null;
        }
        ensureWaypoint(state);
        return state.routeWaypoint;
    }

    /**
     * Phase-manager hook. Any phase outside an active recipe ends transient
     * orchestration state; HOLDING also resets the per-cycle recipe rotation.
     */
    public static void onPhaseActive(EnderDragon dragon, EnderDragonPhase<?> phase) {
        State state = STATES.get(dragon);
        if (!enabled()) {
            if (state != null) {
                clearWindow(state);
                state.usedInCycle.clear();
                state.hurtPlayers.clear();
                state.stagedMainTargetId = -1;
            }
            return;
        }
        state = state(dragon);
        EnderDragonPhase<?> previous = state.lastPhase;
        state.lastPhase = phase;
        if (phase == previous) {
            return;
        }
        if (phase == EnderDragonPhase.HOLDING_PATTERN) {
            clearWindow(state);
            state.usedInCycle.clear();
        } else if (phase != EnderDragonPhase.STRAFE_PLAYER) {
            clearWindow(state);
            if (phase == EnderDragonPhase.DYING || phase == EnderDragonPhase.HOVERING) {
                state.hurtPlayers.clear();
            }
        }
    }

    /** Records a successful player-sourced hurt for the next target selection. */
    public static void onDragonHurt(EnderDragon dragon, @Nullable DamageSource source) {
        if (!enabled() || source == null) {
            return;
        }
        if (!(source.getEntity() instanceof Player player) || !player.isAlive()) {
            return;
        }
        if (dragon.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.DYING) {
            return;
        }
        State state = state(dragon);
        state.hurtPlayers.add(player.getId());
        while (state.hurtPlayers.size() > 4) {
            state.hurtPlayers.remove(state.hurtPlayers.iterator().next());
        }
    }

    /** Called at the start of each dragon aiStep; cleans disabled/dead state. */
    public static void onDragonTickStart(EnderDragon dragon) {
        State state = STATES.get(dragon);
        if (state == null) {
            return;
        }
        if (!enabled()) {
            state.hurtPlayers.clear();
            state.stagedMainTargetId = -1;
            boolean strafeStillNeedsAbort = state.windowActive
                    && dragon.getPhaseManager().getCurrentPhase().getPhase()
                    == EnderDragonPhase.STRAFE_PLAYER;
            if (!strafeStillNeedsAbort) {
                clearWindow(state);
                state.usedInCycle.clear();
            }
            return;
        }
        if (dragon.isRemoved() || dragon.isDeadOrDying()) {
            clearWindow(state);
            state.hurtPlayers.clear();
        }
    }

    private static Recipe chooseRecipe(EnderDragon dragon, State state, LivingEntity main) {
        Recipe[] order = Recipe.values();
        for (int offset = 0; offset < order.length; offset++) {
            Recipe candidate = order[(state.recipeCursor + offset) % order.length];
            if (state.usedInCycle.contains(candidate) || !recipeEligible(dragon, main, candidate)) {
                continue;
            }
            state.recipeCursor = (state.recipeCursor + offset + 1) % order.length;
            return candidate;
        }
        return Recipe.STRAFE_WINDOW;
    }

    private static boolean recipeEligible(EnderDragon dragon, LivingEntity main, Recipe recipe) {
        return switch (recipe) {
            case STRAFE_WINDOW -> true;
            case OVERFLIGHT, FIREBALL_CHARGE -> main.distanceToSqr(dragon) <= FIRE_RANGE_SQR
                    && dragon.hasLineOfSight(main);
            case SWEEP -> main.distanceToSqr(dragon) <= CHARGE_TARGET_RANGE_SQR;
        };
    }

    private static void addWindowTarget(State state, LivingEntity target) {
        if (state.targetCount < state.targetIds.length) {
            state.targetIds[state.targetCount++] = target.getId();
        }
    }

    private static @Nullable LivingEntity nextWindowTarget(EnderDragon dragon, State state) {
        List<LivingEntity> eligible = new ArrayList<>();
        int lowestShots = Integer.MAX_VALUE;
        for (int i = 0; i < state.targetCount; i++) {
            int id = state.targetIds[i];
            int shots = state.shotsPerTarget.getOrDefault(id, 0);
            if (shots >= MAX_SHOTS_PER_TARGET) {
                continue;
            }
            Entity entity = dragon.level().getEntity(id);
            if (!(entity instanceof LivingEntity living) || !isFireLegal(dragon, living)) {
                continue;
            }
            if (shots < lowestShots) {
                lowestShots = shots;
                eligible.clear();
            }
            if (shots == lowestShots) {
                eligible.add(living);
            }
        }
        if (eligible.isEmpty()) {
            return null;
        }
        state.targetCursor = Math.floorMod(state.targetCursor, eligible.size());
        LivingEntity chosen = eligible.get(state.targetCursor);
        state.targetCursor++;
        return chosen;
    }

    private static boolean isFireLegal(EnderDragon dragon, LivingEntity target) {
        return target.isAlive() && dragon.canAttack(target)
                && target.distanceToSqr(dragon) <= FIRE_RANGE_SQR
                && dragon.hasLineOfSight(target);
    }

    private static boolean isLegalPlayerTarget(EnderDragon dragon, LivingEntity target) {
        return target instanceof Player
                && target.isAlive()
                && dragon.canAttack(target)
                && target.distanceToSqr(dragon) <= CHARGE_TARGET_RANGE_SQR;
    }

    private static List<Player> legalPlayers(EnderDragon dragon) {
        List<Player> result = new ArrayList<>();
        if (!(dragon.level() instanceof ServerLevel level)) {
            return result;
        }
        for (ServerPlayer player : level.players()) {
            if (isLegalPlayerTarget(dragon, player)) {
                result.add(player);
            }
        }
        return result;
    }

    private static void clearWindow(State state) {
        state.windowActive = false;
        state.recipe = null;
        state.windowStartTick = 0;
        state.windowEndTick = 0;
        state.mainTargetId = -1;
        state.targetCount = 0;
        state.shotsPerTarget.clear();
        state.shotsFired = 0;
        state.targetCursor = 0;
        state.overflightStarted = false;
        state.overflightClouds = 0;
        state.overflightDirection = null;
        state.routePath = null;
        state.routeFinalPoint = null;
        state.routeWaypoint = null;
        state.routeAtFinal = false;
        state.stagedMainTargetId = -1;
        state.stagedFromOpportunity = false;
    }

    private static void abortToHolding(EnderDragon dragon, State state) {
        clearWindow(state);
        dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
    }

    // ---------------------------------------------------------------------
    // Route helpers (B and D)
    // ---------------------------------------------------------------------

    private static void buildOverflightRoute(EnderDragon dragon, State state, LivingEntity target) {
        Vec3 from = dragon.position();
        Vec3 to = target.position();
        Vec3 delta = new Vec3(to.x - from.x, 0.0D, to.z - from.z);
        Vec3 direction = delta.lengthSqr() > 1.0E-4D ? delta.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        state.overflightDirection = direction;
        Vec3 finalPoint = new Vec3(
                to.x + direction.x * 18.0D,
                target.getY() + 10.0D,
                to.z + direction.z * 18.0D);
        buildRoute(dragon, state, target, finalPoint);
    }

    private static void buildSweepRoute(EnderDragon dragon, State state, LivingEntity target) {
        Vec3 from = dragon.position();
        Vec3 to = target.position();
        Vec3 delta = new Vec3(to.x - from.x, 0.0D, to.z - from.z);
        Vec3 direction = delta.lengthSqr() > 1.0E-4D ? delta.normalize() : new Vec3(0.0D, 0.0D, 1.0D);
        double side = (state.recipeCursor & 1) == 0 ? 1.0D : -1.0D;
        Vec3 perpendicular = new Vec3(-direction.z * side, 0.0D, direction.x * side);
        Vec3 finalPoint = new Vec3(
                to.x + perpendicular.x * 3.0D,
                target.getY() + 2.0D,
                to.z + perpendicular.z * 3.0D);
        buildRoute(dragon, state, target, finalPoint);
    }

    private static void buildRoute(
            EnderDragon dragon,
            State state,
            LivingEntity target,
            Vec3 finalPoint) {
        int start = dragon.findClosestNode();
        int targetNode = dragon.findClosestNode(target.getX(), target.getY(), target.getZ());
        Node finalNode = new Node(
                Mth.floor(finalPoint.x), Mth.floor(finalPoint.y), Mth.floor(finalPoint.z));
        Path path = dragon.findPath(start, targetNode, finalNode);
        state.routePath = path;
        state.routeFinalPoint = finalPoint;
        state.routeWaypoint = null;
        state.routeAtFinal = false;
    }

    private static void ensureWaypoint(State state) {
        if (state.routeWaypoint != null) {
            return;
        }
        if (state.routePath != null && !state.routePath.isDone()) {
            BlockPos pos = state.routePath.getNextNodePos();
            state.routePath.advance();
            state.routeWaypoint = new Vec3(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            state.routeAtFinal = false;
        } else if (state.routeFinalPoint != null) {
            state.routeWaypoint = state.routeFinalPoint;
            state.routeFinalPoint = null;
            state.routeAtFinal = true;
        }
    }

    /**
     * Advances the shared route state. Returns true when the final point has
     * been reached.
     */
    private static boolean advanceRoute(EnderDragon dragon, State state) {
        ensureWaypoint(state);
        if (state.routeWaypoint == null) {
            return true;
        }
        if (dragon.position().distanceToSqr(state.routeWaypoint) <= ROUTE_REACHED_SQR) {
            if (state.routeAtFinal) {
                return true;
            }
            state.routeWaypoint = null;
            ensureWaypoint(state);
            return state.routeWaypoint == null;
        }
        return false;
    }

    private static void tickSweep(EnderDragon dragon, State state, int tick) {
        Entity entity = dragon.level().getEntity(state.mainTargetId);
        if (!(entity instanceof LivingEntity target) || !target.isAlive() || !dragon.canAttack(target)) {
            abortToHolding(dragon, state);
            return;
        }
        if (tick > state.windowEndTick || advanceRoute(dragon, state)) {
            clearWindow(state);
            dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
        }
    }

    private static void tickOverflight(EnderDragon dragon, State state, ServerLevel level, int tick) {
        Entity entity = dragon.level().getEntity(state.mainTargetId);
        if (!(entity instanceof LivingEntity target) || !target.isAlive() || !dragon.canAttack(target)) {
            abortToHolding(dragon, state);
            return;
        }
        double horizontalSqr = horizontalDistanceSqr(dragon, target);
        if (state.overflightClouds == 0 && horizontalSqr <= OVERFLIGHT_FIRST_CLOUD_RANGE_SQR) {
            spawnBreathCloud(level, dragon, target);
            state.overflightClouds++;
            state.overflightLastCloudTick = tick;
        } else if (state.overflightClouds == 1
                && state.overflightClouds < MAX_OVERFLIGHT_CLOUDS
                && tick - state.overflightLastCloudTick >= OVERFLIGHT_CLOUD_SPACING_TICKS) {
            Vec3 direction = state.overflightDirection;
            double passed = direction == null
                    ? 0.0D
                    : (dragon.getX() - target.getX()) * direction.x
                            + (dragon.getZ() - target.getZ()) * direction.z;
            if (direction != null && passed >= 0.0D) {
                spawnBreathCloud(level, dragon, target);
                state.overflightClouds++;
                state.overflightLastCloudTick = tick;
            }
        }
        if (tick > state.windowEndTick || advanceRoute(dragon, state)) {
            clearWindow(state);
            dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
        }
    }

    private static double horizontalDistanceSqr(Entity entity, Entity other) {
        double dx = entity.getX() - other.getX();
        double dz = entity.getZ() - other.getZ();
        return dx * dx + dz * dz;
    }

    /**
     * Spawns the vanilla sitting-breath cloud with the exact vanilla cloud
     * parameters. The cloud column is taken from the current target position
     * and the drop height still uses the vanilla downward search from the
     * dragon head. It never touches existing clouds or the fireball cloud
     * parameters.
     */
    private static void spawnBreathCloud(ServerLevel level, EnderDragon dragon, LivingEntity target) {
        double x = target.getX();
        double z = target.getZ();
        double startY = dragon.head.getY(0.5D);
        double y = startY;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, startY, z);
        while (level.isEmptyBlock(pos)) {
            if (--y < 0.0D) {
                y = startY;
                break;
            }
            pos.set(x, y, z);
        }
        y = Mth.floor(y) + 1;
        AreaEffectCloud cloud = new AreaEffectCloud(level, x, y, z);
        cloud.setOwner(dragon);
        cloud.setRadius(5.0F);
        cloud.setDuration(200);
        cloud.setCustomParticle(PowerParticleOption.create(ParticleTypes.DRAGON_BREATH, 1.0F));
        cloud.setPotionDurationScale(0.25F);
        cloud.addEffect(new MobEffectInstance(MobEffects.INSTANT_DAMAGE));
        level.addFreshEntity(cloud);
    }

    public static boolean isWindowActive(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state != null && state.windowActive;
    }

    public static @Nullable Recipe currentRecipe(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state == null ? null : state.recipe;
    }

    public static int shotsFired(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state == null ? 0 : state.shotsFired;
    }

    public static int targetCount(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state == null ? 0 : state.targetCount;
    }

    public static int overflightCloudsSpawned(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state == null ? 0 : state.overflightClouds;
    }

    /** The currently selected target of an active strafe/recipe window, or -1. */
    public static int currentTargetId(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state == null || !state.windowActive ? -1 : state.mainTargetId;
    }

    public static boolean isHurtPending(EnderDragon dragon) {
        State state = STATES.get(dragon);
        return state != null && !state.hurtPlayers.isEmpty();
    }

    /** Test/cleanup helper: drops all transient choreography state. */
    public static void clearState(EnderDragon dragon) {
        State state = STATES.remove(dragon);
        if (state != null) {
            clearWindow(state);
            state.usedInCycle.clear();
            state.hurtPlayers.clear();
        }
    }
}
