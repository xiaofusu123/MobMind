package com.xiaofusu.modmind.ai.context;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Read-only raid context provider.
 *
 * <p>It reads only the raider's current raid, its wave leader and public raid
 * state. Member grouping remains in {@code RaidRoleService}, which aggregates
 * the full-detail active agents and still requires each member's own target.
 * Nothing here calls {@code setTarget}, writes raid state or creates a
 * leader.</p>
 */
public final class RaidContextProvider implements ContextProvider {
    public static final String EVENT_TYPE = "raid";
    public static final RaidContextProvider INSTANCE = new RaidContextProvider();

    private record Signature(
            Raid raid,
            int wave,
            int leaderId,
            boolean leaderAlive,
            boolean active,
            boolean stopped,
            boolean over,
            boolean betweenWaves,
            boolean firstWaveSpawned,
            boolean started,
            int groupsSpawned,
            int totalRaidersAlive,
            BlockPos center,
            @Nullable UUID targetId,
            boolean targetAlive) {
    }

    private record Tracked(int epoch, Signature signature) {
    }

    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private RaidContextProvider() {
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    @Override
    public List<EventContext> contextsFor(Mob mob) {
        if (!(mob instanceof Raider raider)) {
            return List.of();
        }

        RaidEventContext context = contextOf(raider);
        return context == null ? List.of() : List.of(context);
    }

    public static @Nullable RaidEventContext contextOf(Raider raider) {
        if (!(raider.level() instanceof ServerLevel level)) {
            return null;
        }

        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        Raid raid = raider.getCurrentRaid();
        if (raid == null) {
            state.tracked.remove(raider);
            return null;
        }

        int wave = raider.getWave();
        Raider leader = raid.getLeader(wave);
        boolean leaderAlive = leader != null && leader.isAlive() && !leader.isRemoved();
        LivingEntity target = raider.getTarget();
        UUID targetId = target == null ? null : target.getUUID();
        boolean targetAlive = target != null
                && target.isAlive()
                && !target.isRemoved()
                && target.level() == raider.level();

        Signature signature = new Signature(
                raid,
                wave,
                leader == null ? -1 : leader.getId(),
                leaderAlive,
                raid.isActive(),
                raid.isStopped(),
                raid.isOver(),
                raid.isBetweenWaves(),
                raid.hasFirstWaveSpawned(),
                raid.isStarted(),
                raid.getGroupsSpawned(),
                raid.getTotalRaidersAlive(),
                raid.getCenter().immutable(),
                targetId,
                targetAlive);

        Tracked previous = state.tracked.get(raider);
        int epoch = previous == null
                ? 1
                : previous.signature().equals(signature) ? previous.epoch() : previous.epoch() + 1;
        if (previous == null || !previous.signature().equals(signature)) {
            state.tracked.put(raider, new Tracked(epoch, signature));
        }

        return new RaidEventContext(
                EVENT_TYPE,
                epoch,
                raid,
                wave,
                leader,
                leaderAlive,
                signature.active(),
                signature.stopped(),
                signature.over(),
                signature.betweenWaves(),
                signature.firstWaveSpawned(),
                signature.started(),
                signature.groupsSpawned(),
                signature.totalRaidersAlive(),
                Vec3.atCenterOf(signature.center()),
                signature.targetId(),
                signature.targetAlive());
    }

    @Override
    public void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        state.tracked.entrySet().removeIf(entry -> {
            Mob mob = entry.getKey();
            return mob.isRemoved() || mob.level() != level;
        });
    }

    @Override
    public void onEntityLeave(ServerLevel level, Mob mob) {
        LevelState state = LEVELS.get(level);
        if (state != null) {
            state.tracked.remove(mob);
        }
    }

    @Override
    public void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
    }

    private static final class LevelState {
        final Map<Mob, Tracked> tracked = new IdentityHashMap<>();
    }
}
