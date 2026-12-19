package com.xiaofusu.modmind.ai.role;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import org.jspecify.annotations.Nullable;

/**
 * Raid combat roles. Groups come from the squad ledger (raid + wave + stable
 * formation); Brain activation, own target and a living leader are required
 * per member. Roles never select, share or write targets.
 * See docs/plans/events/raid.md section 3.4.
 */
public final class RaidRoleService {
    public static final int MAX_GROUP_SIZE = RaidSquadService.MAX_SQUAD_SIZE;
    public static final int MAX_ROLE_GROUPS = RaidSquadService.MAX_SQUAD_COUNT;
    public static final int UPDATE_INTERVAL_TICKS = 20;
    public static final int MIN_HOLD_TICKS = 40;

    /** Public view handed to drivers. The epoch changes when the role changes. */
    public record Role(RaidRoleKind kind, int epoch) {
    }

    private record Assignment(
            Raid raid,
            int wave,
            int squadIndex,
            UUID targetId,
            RaidRoleKind kind,
            int epoch,
            long assignedAtGameTime) {
    }

    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private RaidRoleService() {
    }

    /** Recompute role assignments at most once every 20 ticks. */
    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        long now = level.getGameTime();
        if (now < state.nextUpdateGameTime) {
            return;
        }

        state.nextUpdateGameTime = now + UPDATE_INTERVAL_TICKS;
        if (!MobMindConfig.ENABLE_RAID_ROLES.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()) {
            state.assignments.clear();
            return;
        }

        state.epochs.keySet().removeIf(mob -> mob.isRemoved() || mob.level() != level);
        Map<Mob, Assignment> next = new IdentityHashMap<>();
        int roleGroupCount = 0;
        for (RaidSquadService.SquadView squad : RaidSquadService.squads(level)) {
            List<Raider> eligible = new ArrayList<>();
            for (Raider member : squad.members()) {
                if (isRoleEligible(member)) {
                    eligible.add(member);
                }
            }

            if (eligible.isEmpty()) {
                continue;
            }

            if (roleGroupCount >= MAX_ROLE_GROUPS) {
                break;
            }
            roleGroupCount++;

            eligible.sort(Comparator
                    .comparingInt((Raider member) -> hasAssignmentInSquad(state, member, squad) ? 0 : 1)
                    .thenComparingInt(Entity::getId));
            int groupSize = eligible.size();
            for (int index = 0; index < groupSize; index++) {
                Raider member = eligible.get(index);
                MobProfile profile = MobProfiles.get(member.getType());
                if (profile == null) {
                    continue;
                }

                List<RaidRoleKind> allowed = profile.allowedRaidRoles(member);
                RaidRoleKind desired = profile.chooseRaidRole(member, index, groupSize);
                if (desired == null || !allowed.contains(desired)) {
                    continue;
                }

                LivingEntity target = member.getTarget();
                if (target == null) {
                    continue;
                }
                UUID targetId = target.getUUID();
                Assignment previous = state.assignments.get(member);
                if (previous != null) {
                    state.epochs.merge(member, previous.epoch(), Math::max);
                }
                if (previous != null
                        && previous.raid() == squad.raid()
                        && previous.wave() == squad.wave()
                        && previous.squadIndex() == squad.index()
                        && previous.targetId().equals(targetId)) {
                    if (previous.kind() == desired) {
                        next.put(member, previous);
                        continue;
                    }

                    if (now - previous.assignedAtGameTime() < MIN_HOLD_TICKS) {
                        next.put(member, previous);
                        continue;
                    }
                }

                int epoch = state.nextEpoch(member);
                next.put(member, new Assignment(
                        squad.raid(),
                        squad.wave(),
                        squad.index(),
                        targetId,
                        desired,
                        epoch,
                        now));
            }
        }

        state.assignments = next;
    }

    public static void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
    }

    /**
     * @return the current valid role for this member, or null when the profile
     * has no role or the squad/leader/own-target context has changed
     */
    public static @Nullable Role roleOf(Mob mob) {
        if (!MobMindConfig.ENABLE_RAID_ROLES.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !(mob instanceof Raider raider)
                || !(mob.level() instanceof ServerLevel level)) {
            return null;
        }

        LevelState state = LEVELS.get(level);
        if (state == null) {
            return null;
        }

        Assignment assignment = state.assignments.get(mob);
        if (assignment == null || !isStillValid(raider, assignment)) {
            return null;
        }

        return new Role(assignment.kind(), assignment.epoch());
    }

    private static boolean isRoleEligible(Raider raider) {
        Raid raid = raider.getCurrentRaid();
        if (!ActivationEngine.isActive(raider)
                || !ActivationEngine.isFullDetail(raider)
                || raider.isPassenger()
                || raider.isVehicle()
                || !raider.isAlive()
                || raider.isRemoved()
                || raid == null
                || !raid.isActive()
                || raid.isOver()
                || raid.isStopped()
                || !IllagerAccess.hasUsableRaidContext(raider)) {
            return false;
        }

        Raider leader = raid.getLeader(raider.getWave());
        if (leader == null || !leader.isAlive() || leader.isRemoved() || leader == raider) {
            return false;
        }

        LivingEntity target = raider.getTarget();
        if (target == null
                || !target.isAlive()
                || target.isRemoved()
                || target.level() != raider.level()) {
            return false;
        }

        MobProfile profile = MobProfiles.get(raider.getType());
        return profile != null && !profile.allowedRaidRoles(raider).isEmpty();
    }

    private static boolean hasAssignmentInSquad(
            LevelState state,
            Raider member,
            RaidSquadService.SquadView squad) {
        Assignment previous = state.assignments.get(member);
        return previous != null
                && previous.raid() == squad.raid()
                && previous.wave() == squad.wave()
                && previous.squadIndex() == squad.index();
    }

    private static boolean isStillValid(Raider raider, Assignment assignment) {
        if (!ActivationEngine.isActive(raider)
                || !ActivationEngine.isFullDetail(raider)
                || raider.isPassenger()
                || raider.isVehicle()
                || !raider.isAlive()
                || raider.isRemoved()) {
            return false;
        }

        Raid raid = raider.getCurrentRaid();
        if (raid == null || raid != assignment.raid() || !raid.isActive()
                || raid.isOver() || raid.isStopped()) {
            return false;
        }

        if (raider.getWave() != assignment.wave()) {
            return false;
        }

        Integer squadIndex = RaidSquadService.squadIndexOf(raider);
        if (squadIndex == null || squadIndex != assignment.squadIndex()) {
            return false;
        }

        Raider leader = raid.getLeader(assignment.wave());
        if (leader == null || !leader.isAlive() || leader.isRemoved() || leader == raider) {
            return false;
        }

        LivingEntity target = raider.getTarget();
        if (target == null
                || !target.isAlive()
                || target.level() != raider.level()
                || !target.getUUID().equals(assignment.targetId())) {
            return false;
        }

        MobProfile profile = MobProfiles.get(raider.getType());
        return profile != null && profile.allowedRaidRoles(raider).contains(assignment.kind());
    }

    private static final class LevelState {
        long nextUpdateGameTime;
        Map<Mob, Assignment> assignments = new IdentityHashMap<>();
        Map<Mob, Integer> epochs = new IdentityHashMap<>();

        int nextEpoch(Mob member) {
            int epoch = this.epochs.getOrDefault(member, 0) + 1;
            this.epochs.put(member, epoch);
            return epoch;
        }
    }
}
