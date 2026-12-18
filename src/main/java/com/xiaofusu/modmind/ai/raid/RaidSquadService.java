package com.xiaofusu.modmind.ai.raid;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MovementOverlaySupport;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.path.PathService;
import com.xiaofusu.modmind.ai.path.PathService.Result;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Raid squad ledger, shared village route and raid formation steering.
 * See docs/plans/events/raid.md. Targets and raid state are never written.
 */
public final class RaidSquadService {
    public static final int MAX_SQUAD_SIZE = 6;
    public static final int MAX_SQUAD_COUNT = 16;
    public static final double ARRIVE_RADIUS = 2.0D;
    public static final int WAIT_TIMEOUT_TICKS = 80;
    private static final int STALL_TIMEOUT_TICKS = 60;
    private static final float APPROACH_PATH_RANGE = 128.0F;
    private static final float DEFAULT_PATH_RANGE = 16.0F;
    private static final int POI_RADIUS = 48;
    private static final int MAX_VISITED = 16;
    private static final int MAX_REJECTED = 32;
    private static final int MAX_POI_ATTEMPTS = 8;
    private static final long RETRY_DELAY_TICKS = 20L;
    private static final double BOIDS_NEIGHBOR_RADIUS = 12.0D;
    private static final double BOIDS_SEPARATION_RADIUS = 3.0D;
    private static final double FORMATION_SPACING = 1.4D;
    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    public record SquadView(Raid raid, int wave, int index, List<Raider> members) {
    }

    public record RouteView(
            Raid raid,
            int wave,
            int epoch,
            @Nullable BlockPos waypoint,
            int visitedCount) {
    }

    private record WaveKey(Raid raid, int wave) {
    }

    private static final class Member {
        final Raider raider;
        final Raid raid;
        final int wave;
        final int squadIndex;

        Member(Raider raider, Raid raid, int wave, int squadIndex) {
            this.raider = raider;
            this.raid = raid;
            this.wave = wave;
            this.squadIndex = squadIndex;
        }
    }

    private static final class RouteState {
        int epoch = 1;
        @Nullable BlockPos waypoint;
        final Set<BlockPos> visited = new LinkedHashSet<>();
        final Set<BlockPos> rejected = new HashSet<>();
        final Set<Raider> arrived = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Raider> failed = Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<Raider, Long> stalledSince = new IdentityHashMap<>();
        long waitingSince = -1L;
        long nextSelectGameTime;
        @Nullable BlockPos signatureCenter;
        int signatureGroups;
        boolean signatureActive;
        boolean signatureStopped;
        boolean signatureOver;
        boolean signatureStarted;
        boolean signatureBetweenWaves;
    }

    private static final class WaveState {
        final Raid raid;
        final int wave;
        final List<List<Raider>> squads = new ArrayList<>();
        final RouteState route = new RouteState();

        WaveState(Raid raid, int wave) {
            this.raid = raid;
            this.wave = wave;
            captureSignature(this.route, raid);
        }

        boolean allSquadsEmpty() {
            for (List<Raider> squad : this.squads) {
                if (!squad.isEmpty()) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final class LevelState {
        final Map<WaveKey, WaveState> waves = new HashMap<>();
        final Map<Raider, Member> members = new IdentityHashMap<>();
        final Map<Raider, ApproachState> approaches = new IdentityHashMap<>();
    }

    private static final class ApproachState {
        long nextAttemptGameTime;
        long lastProgressGameTime;
        @Nullable Vec3 lastPosition;
    }

    private RaidSquadService() {
    }

    /** Install the no-target goal and normalize the documented priority order. */
    public static void ensureGoal(Raider raider) {
        GoalSelector selector = raider.goalSelector;
        for (WrappedGoal wrapped : selector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof SharedRaidVillageGoal) {
                return;
            }
        }

        reprioritize(selector, 4, 5, "net.minecraft.world.entity.raid.Raider$RaiderMoveThroughVillageGoal");
        reprioritize(selector, 4, 5, "net.minecraft.world.entity.monster.PatrollingMonster$LongDistancePatrolGoal");
        reprioritize(selector, 5, 8, "net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal");

        selector.addGoal(4, new SharedRaidVillageGoal(raider));
    }

    private static void reprioritize(
            GoalSelector selector,
            int oldPriority,
            int newPriority,
            String goalClassName) {
        List<Goal> goals = new ArrayList<>();
        for (WrappedGoal wrapped : selector.getAvailableGoals()) {
            if (wrapped.getPriority() <= oldPriority
                    && wrapped.getGoal().getClass().getName().equals(goalClassName)) {
                goals.add(wrapped.getGoal());
            }
        }

        for (Goal goal : goals) {
            selector.removeGoal(goal);
            selector.addGoal(newPriority, goal);
        }
    }

    /** Per-tick self-registration point for raiders (called from the Raider tick hook). */
    public static void observe(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return;
        }
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        assistRaidApproach(level, state, raider);
        Member current = state.members.get(raider);
        if (!isMemberEligible(raider)) {
            if (current != null) {
                unregister(level, state, raider);
            }
            return;
        }

        Raid raid = raider.getCurrentRaid();
        int wave = raider.getWave();
        if (current != null
                && current.raid == raid
                && current.wave == wave
                && isStillInSquad(state, current)) {
            return;
        }

        if (current != null) {
            unregister(level, state, raider);
        }

        WaveState waveState = state.waves.computeIfAbsent(new WaveKey(raid, wave), key -> new WaveState(key.raid(), key.wave()));
        int index = assignSquad(waveState, raider);
        if (index < 0) {
            return;
        }

        state.members.put(raider, new Member(raider, raid, wave, index));
    }

    /** Called from EntityJoinLevelEvent so goals are installed before the first AI tick. */
    public static void onMobJoin(ServerLevel level, Mob mob) {
        if (mob instanceof Raider raider) {
            ensureGoal(raider);
            observe(raider);
        }
    }

    public static void onEntityLeave(ServerLevel level, Mob mob) {
        LevelState state = LEVELS.get(level);
        if (state == null || !(mob instanceof Raider raider)) {
            return;
        }

        state.approaches.remove(raider);
        unregister(level, state, raider);
    }

    public static void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
    }

    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        if (!MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()) {
            state.members.clear();
            state.waves.clear();
            state.approaches.clear();
            return;
        }

        for (Raider raider : new ArrayList<>(state.members.keySet())) {
            if (raider.isRemoved() || raider.level() != level || !isMemberEligible(raider)) {
                unregister(level, state, raider);
            }
        }

        for (WaveState waveState : new ArrayList<>(state.waves.values())) {
            if (waveState.raid.isOver() || waveState.raid.isStopped() || !waveState.raid.isActive()) {
                state.waves.remove(new WaveKey(waveState.raid, waveState.wave));
                continue;
            }
            validateRoute(waveState);
        }

        state.waves.entrySet().removeIf(entry -> entry.getValue().allSquadsEmpty());
        state.approaches.keySet().removeIf(raider -> raider.isRemoved()
                || raider.level() != level
                || raider.getCurrentRaid() == null
                || !raider.getCurrentRaid().isActive()
                || raider.getCurrentRaid().isOver());
    }

    private static boolean isMemberEligible(Raider raider) {
        if (!MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !raider.isAlive()
                || raider.isRemoved()
                || raider.isNoAi()
                || raider.isPassenger()) {
            return false;
        }

        Raid raid = raider.getCurrentRaid();
        if (raid == null || !raid.isActive() || raid.isOver() || raid.isStopped()) {
            return false;
        }

        return ActivationEngine.isFullDetail(raider);
    }

    private static boolean isStillInSquad(LevelState state, Member member) {
        WaveState waveState = state.waves.get(new WaveKey(member.raid, member.wave));
        if (waveState == null || member.squadIndex >= waveState.squads.size()) {
            return false;
        }
        return waveState.squads.get(member.squadIndex).contains(member.raider);
    }

    private static int assignSquad(WaveState waveState, Raider raider) {
        for (int index = 0; index < waveState.squads.size(); index++) {
            List<Raider> squad = waveState.squads.get(index);
            if (squad.contains(raider)) {
                return index;
            }
        }

        for (int index = 0; index < waveState.squads.size(); index++) {
            List<Raider> squad = waveState.squads.get(index);
            if (squad.size() < MAX_SQUAD_SIZE) {
                squad.add(raider);
                return index;
            }
        }

        if (waveState.squads.size() >= MAX_SQUAD_COUNT) {
            return -1;
        }

        List<Raider> squad = new ArrayList<>(MAX_SQUAD_SIZE);
        squad.add(raider);
        waveState.squads.add(squad);
        return waveState.squads.size() - 1;
    }

    private static void unregister(ServerLevel level, LevelState state, Raider raider) {
        Member member = state.members.remove(raider);
        if (member == null) {
            return;
        }

        WaveKey key = new WaveKey(member.raid, member.wave);
        WaveState waveState = state.waves.get(key);
        if (waveState != null) {
            if (member.squadIndex < waveState.squads.size()) {
                waveState.squads.get(member.squadIndex).remove(raider);
            }
            waveState.route.arrived.remove(raider);
            waveState.route.failed.remove(raider);
            waveState.route.stalledSince.remove(raider);
            while (!waveState.squads.isEmpty() && waveState.squads.get(waveState.squads.size() - 1).isEmpty()) {
                waveState.squads.remove(waveState.squads.size() - 1);
            }
            if (waveState.allSquadsEmpty()) {
                state.waves.remove(key);
            }
        }
    }

    public static boolean isMember(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return false;
        }
        LevelState state = LEVELS.get(level);
        return state != null && state.members.containsKey(raider);
    }

    public static @Nullable Integer squadIndexOf(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return null;
        }
        LevelState state = LEVELS.get(level);
        Member member = state == null ? null : state.members.get(raider);
        return member == null ? null : member.squadIndex;
    }

    public static List<Raider> squadMembers(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return List.of();
        }
        LevelState state = LEVELS.get(level);
        Member member = state == null ? null : state.members.get(raider);
        if (member == null) {
            return List.of();
        }
        WaveState waveState = state.waves.get(new WaveKey(member.raid, member.wave));
        if (waveState == null || member.squadIndex >= waveState.squads.size()) {
            return List.of();
        }
        return List.copyOf(waveState.squads.get(member.squadIndex));
    }

    public static List<SquadView> squads(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return List.of();
        }

        List<SquadView> result = new ArrayList<>();
        for (WaveState waveState : state.waves.values()) {
            for (int index = 0; index < waveState.squads.size(); index++) {
                List<Raider> members = waveState.squads.get(index);
                if (!members.isEmpty()) {
                    result.add(new SquadView(waveState.raid, waveState.wave, index, List.copyOf(members)));
                }
            }
        }
        return result;
    }

    public static @Nullable RouteView routeOf(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return null;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState == null) {
            return null;
        }
        RouteState route = waveState.route;
        return new RouteView(
                waveState.raid,
                waveState.wave,
                route.epoch,
                route.waypoint == null ? null : route.waypoint.immutable(),
                route.visited.size());
    }

    public static @Nullable BlockPos currentWaypoint(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return null;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState == null || waveState.route.waypoint == null) {
            return null;
        }
        return waveState.route.waypoint.immutable();
    }

    public static boolean canUseSharedGoal(Raider raider) {
        return isSharedGoalEligible(raider) && ensureWaypoint(raider);
    }

    public static boolean canContinueSharedGoal(Raider raider) {
        if (!isSharedGoalEligible(raider)) {
            return false;
        }
        WaveState waveState = waveState((ServerLevel)raider.level(), raider);
        return waveState != null && waveState.route.waypoint != null;
    }

    private static boolean isSharedGoalEligible(Raider raider) {
        if (!MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !raider.isAlive()
                || raider.isRemoved()
                || raider.isNoAi()
                || raider.isPassenger()
                || raider.getTarget() != null
                || !(raider.level() instanceof ServerLevel level)) {
            return false;
        }

        Raid raid = raider.getCurrentRaid();
        if (raid == null
                || !raid.isActive()
                || raid.isOver()
                || raid.isStopped()
                || raid.isVictory()
                || raid.isLoss()
                || raid.isBetweenWaves()) {
            return false;
        }

        if (!isMember(raider) || !level.isVillage(raider.blockPosition())) {
            return false;
        }

        return true;
    }

    public static void onSharedGoalStart(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState != null) {
            waveState.route.arrived.remove(raider);
            waveState.route.failed.remove(raider);
            waveState.route.stalledSince.remove(raider);
        }
    }

    public static void onSharedGoalStop(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState != null) {
            waveState.route.arrived.remove(raider);
            waveState.route.failed.remove(raider);
            waveState.route.stalledSince.remove(raider);
        }
    }

    public static void tickSharedGoal(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState == null) {
            return;
        }
        validateRoute(waveState);
        if (waveState.route.waypoint == null && !ensureWaypoint(raider)) {
            if (!raider.isPassenger()) {
                raider.getNavigation().stop();
            }
            return;
        }

        BlockPos waypoint = waveState.route.waypoint;
        if (waypoint == null) {
            return;
        }

        Vec3 target = Vec3.atCenterOf(waypoint);
        if (raider.distanceToSqr(target) <= ARRIVE_RADIUS * ARRIVE_RADIUS) {
            raider.getNavigation().stop();
            waveState.route.failed.remove(raider);
            waveState.route.stalledSince.remove(raider);
            noteArrival(waveState, raider);
            return;
        }

        if (raider instanceof Evoker && hasPlayerWithin(raider, 9.0D)) {
            // Do not pull the evoker back into its vanilla player-avoidance radius.
            raider.getNavigation().stop();
            waveState.route.stalledSince.remove(raider);
            return;
        }

        RouteState route = waveState.route;
        long now = level.getGameTime();
        if (raider.getNavigation().isDone()) {
            Long since = route.stalledSince.get(raider);
            if (since == null) {
                route.stalledSince.put(raider, now);
            } else if (now - since >= STALL_TIMEOUT_TICKS) {
                route.stalledSince.remove(raider);
                route.failed.add(raider);
                settleRoute(waveState, now);
                return;
            }
        } else {
            route.stalledSince.remove(raider);
        }

        SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                raider,
                waypoint.getX() + 0.5D,
                waypoint.getY(),
                waypoint.getZ() + 0.5D,
                1.05D,
                waypoint.immutable());
        if (outcome == SafeMovement.PointOutcome.UNSAFE
                || outcome == SafeMovement.PointOutcome.UNREACHABLE) {
            waveState.route.failed.add(raider);
            waveState.route.stalledSince.remove(raider);
            raider.getNavigation().stop();
            settleRoute(waveState, level.getGameTime());
        } else {
            waveState.route.failed.remove(raider);
        }
    }

    private static boolean ensureWaypoint(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return false;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState == null) {
            return false;
        }
        validateRoute(waveState);
        RouteState route = waveState.route;
        if (route.waypoint != null) {
            return true;
        }

        long now = level.getGameTime();
        if (now < route.nextSelectGameTime) {
            return false;
        }

        BlockPos chosen = chooseWaypoint(level, waveState, raider);
        if (chosen != null) {
            route.waypoint = chosen.immutable();
            route.arrived.clear();
            route.failed.clear();
            route.stalledSince.clear();
            route.waitingSince = -1L;
            route.epoch++;
            return true;
        }

        route.nextSelectGameTime = now + RETRY_DELAY_TICKS;
        return false;
    }

    private static @Nullable BlockPos chooseWaypoint(
            ServerLevel level,
            WaveState waveState,
            Raider probe) {
        RouteState route = waveState.route;
        BlockPos origin = waveState.raid.getCenter();
        PoiManager poiManager = level.getPoiManager();
        boolean clearedVisited = false;

        for (int attempt = 0; attempt < MAX_POI_ATTEMPTS; attempt++) {
            var poi = poiManager.getRandom(
                    holder -> holder.is(PoiTypes.HOME),
                    pos -> !route.visited.contains(pos) && !route.rejected.contains(pos),
                    PoiManager.Occupancy.ANY,
                    origin,
                    POI_RADIUS,
                    level.random);
            if (poi.isEmpty()) {
                if (!clearedVisited && !route.visited.isEmpty()) {
                    route.visited.clear();
                    clearedVisited = true;
                    continue;
                }
                break;
            }

            BlockPos candidate = poi.get().immutable();
            if (isSafeWaypoint(probe, candidate)) {
                return candidate;
            }

            if (route.rejected.size() < MAX_REJECTED) {
                route.rejected.add(candidate);
            }
        }

        BlockPos center = origin.immutable();
        if (!route.rejected.contains(center) && isSafeWaypoint(probe, center)) {
            return center;
        }

        return null;
    }

    private static boolean isSafeWaypoint(Raider probe, BlockPos pos) {
        PathService.SafeProbe probeResult = PathService.probeSafe(
                probe,
                pos.getX() + 0.5D,
                pos.getY(),
                pos.getZ() + 0.5D,
                1);
        return probeResult.completeAndSafe();
    }

    private static void noteArrival(WaveState waveState, Raider raider) {
        RouteState route = waveState.route;
        ServerLevel level = (ServerLevel)raider.level();
        long now = level.getGameTime();
        route.arrived.add(raider);
        route.failed.remove(raider);
        settleRoute(waveState, now);
    }

    private static void settleRoute(WaveState waveState, long now) {
        RouteState route = waveState.route;
        if (route.waitingSince < 0L) {
            route.waitingSince = now;
        }

        boolean anyEngaged = false;
        boolean allArrived = true;
        boolean anyFollowing = false;
        for (List<Raider> squad : waveState.squads) {
            for (Raider member : squad) {
                if (member.isRemoved() || !member.isAlive() || member.isPassenger()) {
                    continue;
                }
                if (member.getTarget() != null) {
                    anyEngaged = true;
                    continue;
                }
                anyFollowing = true;
                if (!route.arrived.contains(member) && !route.failed.contains(member)) {
                    allArrived = false;
                }
            }
        }

        if (!anyFollowing
                || allArrived
                || anyEngaged
                || now - route.waitingSince >= WAIT_TIMEOUT_TICKS) {
            if (route.arrived.isEmpty() && !route.failed.isEmpty() && route.waypoint != null) {
                rejectWaypoint(waveState, route.waypoint);
            }
            advanceWaypoint(waveState);
        }
    }

    private static void advanceWaypoint(WaveState waveState) {
        RouteState route = waveState.route;
        if (route.waypoint != null) {
            if (!route.rejected.contains(route.waypoint)) {
                route.visited.add(route.waypoint);
                while (route.visited.size() > MAX_VISITED) {
                    var iterator = route.visited.iterator();
                    iterator.next();
                    iterator.remove();
                }
            }
        }

        route.waypoint = null;
        route.arrived.clear();
        route.failed.clear();
        route.stalledSince.clear();
        route.waitingSince = -1L;
        route.nextSelectGameTime = 0L;
        route.epoch++;
    }

    private static void rejectWaypoint(WaveState waveState, BlockPos waypoint) {
        if (waveState.route.rejected.size() < MAX_REJECTED) {
            waveState.route.rejected.add(waypoint.immutable());
        }
    }

    private static void validateRoute(WaveState waveState) {
        RouteState route = waveState.route;
        Raid raid = waveState.raid;
        boolean changed = route.signatureCenter == null
                || !route.signatureCenter.equals(raid.getCenter())
                || route.signatureGroups != raid.getGroupsSpawned()
                || route.signatureActive != raid.isActive()
                || route.signatureStopped != raid.isStopped()
                || route.signatureOver != raid.isOver()
                || route.signatureStarted != raid.isStarted()
                || route.signatureBetweenWaves != raid.isBetweenWaves();
        if (!changed) {
            return;
        }

        route.waypoint = null;
        route.visited.clear();
        route.rejected.clear();
        route.arrived.clear();
        route.failed.clear();
        route.stalledSince.clear();
        route.waitingSince = -1L;
        route.nextSelectGameTime = 0L;
        route.epoch++;
        captureSignature(route, raid);
    }

    private static void captureSignature(RouteState route, Raid raid) {
        route.signatureCenter = raid.getCenter().immutable();
        route.signatureGroups = raid.getGroupsSpawned();
        route.signatureActive = raid.isActive();
        route.signatureStopped = raid.isStopped();
        route.signatureOver = raid.isOver();
        route.signatureStarted = raid.isStarted();
        route.signatureBetweenWaves = raid.isBetweenWaves();
    }

    private static @Nullable WaveState waveState(ServerLevel level, Raider raider) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return null;
        }
        Member member = state.members.get(raider);
        if (member == null) {
            return null;
        }
        return state.waves.get(new WaveKey(member.raid, member.wave));
    }

    /** True while the shared no-target goal is actively running for this raider. */
    public static boolean isSharedGoalRunning(Raider raider) {
        for (WrappedGoal wrapped : raider.goalSelector.getAvailableGoals()) {
            if (wrapped.isRunning() && wrapped.getGoal() instanceof SharedRaidVillageGoal) {
                return true;
            }
        }
        return false;
    }

    /** Route waypoint, else the centroid of the same squad; used by follow support. */
    public static @Nullable Vec3 followAnchor(Mob mob) {
        if (!(mob instanceof Raider raider) || !(raider.level() instanceof ServerLevel level)) {
            return null;
        }
        WaveState waveState = waveState(level, raider);
        if (waveState != null && waveState.route.waypoint != null) {
            return Vec3.atCenterOf(waveState.route.waypoint);
        }

        List<Raider> squad = squadMembers(raider);
        if (squad.size() <= 1) {
            return null;
        }

        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        int count = 0;
        for (Raider member : squad) {
            if (member == raider || member.isRemoved() || !member.isAlive()) {
                continue;
            }
            x += member.getX();
            y += member.getY();
            z += member.getZ();
            count++;
        }
        return count == 0 ? null : new Vec3(x / count, y / count, z / count);
    }

    /** Centroid of the other living members of the same squad. */
    public static @Nullable Vec3 squadCenter(Mob mob) {
        if (!(mob instanceof Raider raider)) {
            return null;
        }
        List<Raider> squad = squadMembers(raider);
        if (squad.size() <= 1) {
            return null;
        }

        double x = 0.0D;
        double y = 0.0D;
        double z = 0.0D;
        int count = 0;
        for (Raider member : squad) {
            if (member == raider || member.isRemoved() || !member.isAlive()) {
                continue;
            }
            x += member.getX();
            y += member.getY();
            z += member.getZ();
            count++;
        }
        return count == 0 ? null : new Vec3(x / count, y / count, z / count);
    }

    /**
     * Stable support point that stays inside the unit's attack range while
     * moving toward the squad/target direction. Returns null when the squad is
     * already close enough.
     */
    public static @Nullable Vec3 supportAnchor(Mob mob, LivingEntity target, double attackRange) {
        if (!(mob instanceof Raider raider)) {
            return null;
        }

        Vec3 center = squadCenter(raider);
        if (center == null) {
            BlockPos waypoint = currentWaypoint(raider);
            if (waypoint != null) {
                center = Vec3.atCenterOf(waypoint);
            }
        }
        if (center == null || mob.position().distanceToSqr(center) <= 144.0D) {
            return null;
        }

        Vec3 targetPos = target.position();
        Vec3 delta = new Vec3(center.x - targetPos.x, 0.0D, center.z - targetPos.z);
        double length = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        if (length < 1.0E-4D) {
            return center;
        }

        double maxOffset = Math.max(1.5D, attackRange - 1.5D);
        double offset = Math.min(length, maxOffset);
        return new Vec3(
                targetPos.x + delta.x / length * offset,
                targetPos.y,
                targetPos.z + delta.z / length * offset);
    }

    public static boolean hasPlayerWithin(Mob mob, double radius) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        double radiusSq = radius * radius;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()
                    && !player.isCreative()
                    && player.distanceToSqr(mob) <= radiusSq) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fallback for vanilla PathfindToRaidGoal failing outside the village
     * (ravines, large obstacles): only when the raider has no current path,
     * steer a partial vanilla path toward the raid center. Recruitment in the
     * vanilla goal is unaffected because our path is installed after its tick.
     */
    private static void assistRaidApproach(ServerLevel level, LevelState state, Raider raider) {
        if (!MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()) {
            return;
        }

        Raid raid = raider.getCurrentRaid();
        if (raid == null
                || !raid.isActive()
                || raid.isOver()
                || raid.isStopped()
                || raider.getTarget() != null
                || raider.isRemoved()
                || !raider.isAlive()
                || raider.isNoAi()
                || raider.isPassenger()
                || level.isVillage(raider.blockPosition())) {
            return;
        }

        long now = level.getGameTime();
        ApproachState approach = state.approaches.computeIfAbsent(raider, ignored -> new ApproachState());
        Vec3 position = raider.position();
        double dx = approach.lastPosition == null ? Double.MAX_VALUE : approach.lastPosition.x - position.x;
        double dz = approach.lastPosition == null ? Double.MAX_VALUE : approach.lastPosition.z - position.z;
        if (approach.lastPosition == null || dx * dx + dz * dz > 0.0625D) {
            approach.lastPosition = position;
            approach.lastProgressGameTime = now;
        }
        if (!raider.getNavigation().isDone()) {
            if (now - approach.lastProgressGameTime < 40L) {
                return;
            }
            raider.getNavigation().stop();
            approach.nextAttemptGameTime = now;
        }
        if (now < approach.nextAttemptGameTime) {
            return;
        }
        approach.nextAttemptGameTime = now + 10L;

        BlockPos target = raid.getCenter();
        if (!level.hasChunkAt(target)) {
            Vec3 delta = Vec3.atCenterOf(target).subtract(raider.position());
            double length = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
            if (length > 1.0E-4D) {
                Vec3 near = raider.position().add(delta.x / length * 16.0D, 0.0D, delta.z / length * 16.0D);
                target = BlockPos.containing(near.x, raider.getY(), near.z);
            }
        }

        PathNavigation navigation = raider.getNavigation();
        navigation.setRequiredPathLength(APPROACH_PATH_RANGE);
        Result result;
        try {
            result = PathService.requestNativeBlock(raider, target, 1, target);
        } finally {
            navigation.setRequiredPathLength(DEFAULT_PATH_RANGE);
        }
        if (result.success() && result.path() != null && result.path().getNodeCount() > 0) {
            navigation.moveTo(result.path(), 1.0D);
        }
    }

    /** Bounded post-MoveControl squad steering force. */
    public static void applyBoids(Mob mob) {
        if (!(mob instanceof Raider raider)
                || !MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_BOIDS.getAsBoolean()
                || !isMember(mob)
                || !ActivationEngine.isFullDetail(mob)
                || !MovementOverlaySupport.canApply(mob)
                || mob.horizontalCollision
                || !(mob.level() instanceof ServerLevel level)) {
            return;
        }

        boolean brainActive = ActivationEngine.isActive(mob);
        boolean following = raider.getTarget() == null && isSharedGoalRunning(raider);
        if (!brainActive && !following) {
            return;
        }

        if (mob instanceof SpellcasterIllager spellcaster
                && IllagerAccess.spellCastingTicks(spellcaster) > 0) {
            return;
        }

        if (mob instanceof Ravager ravager && IllagerAccess.isRavagerImmobile(ravager)) {
            return;
        }

        List<Raider> squad = squadMembers(mob);
        if (squad.size() <= 1) {
            return;
        }

        List<Raider> neighbors = new ArrayList<>();
        for (Raider other : squad) {
            if (other != mob
                    && !other.isRemoved()
                    && other.isAlive()
                    && other.level() == level
                    && ActivationEngine.isFullDetail(other)
                    && mob.distanceToSqr(other) <= BOIDS_NEIGHBOR_RADIUS * BOIDS_NEIGHBOR_RADIUS) {
                neighbors.add(other);
            }
        }

        if (neighbors.isEmpty()) {
            return;
        }

        neighbors.sort(java.util.Comparator.comparingInt(Entity::getId));
        int limit = Math.min(MobMindConfig.BOIDS_MAX_NEIGHBORS.getAsInt(), neighbors.size());
        Vec3 separation = Vec3.ZERO;
        Vec3 centroid = Vec3.ZERO;
        Vec3 alignment = Vec3.ZERO;
        int cohesionCount = 0;

        for (int index = 0; index < limit; index++) {
            Raider other = neighbors.get(index);
            double dx = mob.getX() - other.getX();
            double dz = mob.getZ() - other.getZ();
            double distanceSq = dx * dx + dz * dz;
            if (distanceSq < BOIDS_SEPARATION_RADIUS * BOIDS_SEPARATION_RADIUS) {
                double distance = Math.sqrt(distanceSq);
                if (distance < 1.0E-4D) {
                    double sign = (mob.getId() & 1) == 0 ? 1.0D : -1.0D;
                    separation = separation.add(sign, 0.0D, 0.0D);
                } else {
                    double weight = (BOIDS_SEPARATION_RADIUS - distance) / BOIDS_SEPARATION_RADIUS;
                    separation = separation.add(dx / distance * weight, 0.0D, dz / distance * weight);
                }
            }

            centroid = centroid.add(other.getX(), other.getY(), other.getZ());
            Vec3 velocity = other.getDeltaMovement();
            double horizontal = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
            if (horizontal > 1.0E-4D) {
                alignment = alignment.add(velocity.x / horizontal, 0.0D, velocity.z / horizontal);
            }
            cohesionCount++;
        }

        Vec3 steering = separation.scale(1.0D);
        if (cohesionCount > 0) {
            Vec3 center = centroid.scale(1.0D / cohesionCount);
            Vec3 toCenter = new Vec3(center.x - mob.getX(), 0.0D, center.z - mob.getZ());
            double centerDistance = Math.sqrt(toCenter.x * toCenter.x + toCenter.z * toCenter.z);
            if (centerDistance > 1.0E-4D) {
                steering = steering.add(
                        toCenter.x / centerDistance * 0.5D,
                        0.0D,
                        toCenter.z / centerDistance * 0.5D);
            }

            if (alignment.lengthSqr() > 1.0E-6D) {
                steering = steering.add(alignment.scale(0.15D));
            }
        }

        LivingEntity target = raider.getTarget();
        if (!brainActive && target == null) {
            Vec3 formation = formationSteering(mob, squad);
            steering = steering.add(formation);
        }

        RaidRoleService.Role role = RaidRoleService.roleOf(raider);
        if (role != null && role.kind() == RaidRoleKind.FLANK && target != null
                && !mob.isWithinMeleeAttackRange(target)) {
            Vec3 flank = flankSteering(mob, target, squad);
            steering = steering.add(flank);
        }

        double length = steering.length();
        if (length < 1.0E-4D) {
            return;
        }

        double strength = MobMindConfig.BOIDS_STRENGTH.getAsDouble() * Math.min(1.0D, length);
        MovementOverlaySupport.applyHorizontalPush(mob, steering.x, steering.z, strength);
    }

    private static Vec3 formationSteering(Mob mob, List<Raider> squad) {
        BlockPos waypoint = currentWaypoint(mob);
        if (waypoint == null) {
            return Vec3.ZERO;
        }

        int slot = squad.indexOf(mob);
        if (slot < 0) {
            return Vec3.ZERO;
        }

        double side = (slot % 2 == 0 ? 1.0D : -1.0D) * (1.0D + slot / 2) * FORMATION_SPACING;
        Vec3 toward = new Vec3(waypoint.getX() + 0.5D - mob.getX(), 0.0D, waypoint.getZ() + 0.5D - mob.getZ());
        double length = Math.sqrt(toward.x * toward.x + toward.z * toward.z);
        if (length < 1.0E-4D) {
            return Vec3.ZERO;
        }

        double fade = Math.min(1.0D, Math.max(0.0D, (length - 3.0D) / 6.0D));
        if (fade <= 0.0D) {
            return Vec3.ZERO;
        }

        double rightX = -toward.z / length;
        double rightZ = toward.x / length;
        Vec3 want = new Vec3(
                waypoint.getX() + 0.5D + rightX * side - mob.getX(),
                0.0D,
                waypoint.getZ() + 0.5D + rightZ * side - mob.getZ());
        double wantLength = Math.sqrt(want.x * want.x + want.z * want.z);
        if (wantLength < 1.0E-4D) {
            return Vec3.ZERO;
        }

        double weight = Math.min(0.5D, wantLength) * fade;
        return new Vec3(want.x / wantLength * weight, 0.0D, want.z / wantLength * weight);
    }

    private static Vec3 flankSteering(Mob mob, LivingEntity target, List<Raider> squad) {
        double dx = target.getX() - mob.getX();
        double dz = target.getZ() - mob.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            return Vec3.ZERO;
        }

        int slot = Math.max(0, squad.indexOf(mob));
        double side = (slot & 1) == 0 ? 1.0D : -1.0D;
        return new Vec3(-dz / length * side, 0.0D, dx / length * side);
    }
}
