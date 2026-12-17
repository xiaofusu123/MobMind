package com.xiaofusu.modmind.ai.role;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import org.jspecify.annotations.Nullable;

/**
 * Read-only raid role provider. A role group is keyed by raid + wave + shared
 * target; members must each already hold that target through the vanilla
 * target selector. The service never calls {@code setTarget}, never creates
 * or promotes a leader, and never writes to {@link Raid} or {@link Raider}
 * state. It only records deterministic HOLD_RANGE/PRESSURE/FLANK roles from
 * the profile's declared role set.
 */
public final class RaidRoleService {
    public static final int MAX_GROUP_SIZE = 6;
    public static final int MAX_ROLE_GROUPS = 16;
    public static final int UPDATE_INTERVAL_TICKS = 20;
    public static final int MIN_HOLD_TICKS = 40;

    /** Public view handed to drivers. The epoch changes when the role changes. */
    public record Role(RaidRoleKind kind, int epoch) {
    }

    private record GroupKey(Raid raid, int wave, UUID targetId) {
    }

    private record Assignment(
            Raid raid,
            int wave,
            UUID targetId,
            RaidRoleKind kind,
            int epoch,
            long assignedAtGameTime) {
    }

    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private RaidRoleService() {
    }

    /**
     * Recompute role groups at most once every 20 ticks. Called after the
     * activation engine so the active agent snapshot is current.
     */
    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        long now = level.getGameTime();
        if (now < state.nextUpdateGameTime) {
            return;
        }

        state.nextUpdateGameTime = now + UPDATE_INTERVAL_TICKS;
        if (!MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_ROLES.getAsBoolean()) {
            state.assignments.clear();
            return;
        }

        List<Mob> active = new ArrayList<>(ActivationEngine.activeMobs(level));
        active.sort(Comparator.comparingInt(Entity::getId));

        Map<GroupKey, List<Raider>> groups = new LinkedHashMap<>();
        for (Mob mob : active) {
            if (!(mob instanceof Raider raider) || !isGroupMember(raider)) {
                continue;
            }

            MobProfile profile = MobProfiles.get(raider.getType());
            if (profile == null || profile.allowedRaidRoles(raider).isEmpty()) {
                continue;
            }

            Raid raid = raider.getCurrentRaid();
            LivingEntity target = raider.getTarget();
            if (raid == null || target == null) {
                continue;
            }

            GroupKey key = new GroupKey(raid, raider.getWave(), target.getUUID());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(raider);
        }

        Map<Mob, Assignment> next = new IdentityHashMap<>();
        int groupCount = 0;
        for (Map.Entry<GroupKey, List<Raider>> entry : groups.entrySet()) {
            if (groupCount >= MAX_ROLE_GROUPS) {
                break;
            }

            List<Raider> members = entry.getValue();
            GroupKey key = entry.getKey();
            // Prefer members that already held a role in this exact group so a
            // new arrival cannot evict them from the six-member group on the
            // next 20-tick update. This is the membership hysteresis.
            members.sort(Comparator
                    .comparingInt((Raider member) -> hasAssignmentInGroup(state, member, key) ? 0 : 1)
                    .thenComparingInt(Entity::getId));
            int memberCount = Math.min(members.size(), MAX_GROUP_SIZE);
            if (memberCount == 0) {
                continue;
            }

            groupCount++;
            for (int index = 0; index < memberCount; index++) {
                Raider member = members.get(index);
                MobProfile profile = MobProfiles.get(member.getType());
                if (profile == null) {
                    continue;
                }

                List<RaidRoleKind> allowed = profile.allowedRaidRoles(member);
                RaidRoleKind desired = profile.chooseRaidRole(member, index, memberCount);
                if (desired == null || !allowed.contains(desired)) {
                    continue;
                }

                Assignment previous = state.assignments.get(member);
                if (previous != null
                        && previous.raid() == key.raid()
                        && previous.wave() == key.wave()
                        && previous.targetId().equals(key.targetId())) {
                    if (previous.kind() == desired) {
                        next.put(member, previous);
                        continue;
                    }

                    if (now - previous.assignedAtGameTime() < MIN_HOLD_TICKS) {
                        next.put(member, previous);
                        continue;
                    }
                }

                int epoch = previous == null ? 1 : previous.epoch() + 1;
                next.put(member, new Assignment(
                        key.raid(),
                        key.wave(),
                        key.targetId(),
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
     * has no role or the raid/wave/leader/target context has changed
     */
    public static @Nullable Role roleOf(Mob mob) {
        if (!MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_ROLES.getAsBoolean()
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

    private static boolean isGroupMember(Raider raider) {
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
                || !IllagerAccess.hasUsableRaidContext(raider)) {
            return false;
        }

        Raider leader = raid.getLeader(raider.getWave());
        return leader != raider;
    }

    private static boolean hasAssignmentInGroup(LevelState state, Raider member, GroupKey key) {
        Assignment previous = state.assignments.get(member);
        return previous != null
                && previous.raid() == key.raid()
                && previous.wave() == key.wave()
                && previous.targetId().equals(key.targetId());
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
        if (raid == null || raid != assignment.raid() || !raid.isActive() || raid.isOver()) {
            return false;
        }

        if (raider.getWave() != assignment.wave()) {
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
    }
}
