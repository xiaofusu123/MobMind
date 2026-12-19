package com.xiaofusu.modmind.ai.context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.xiaofusu.modmind.MobMind;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawner;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Read-only trial-spawner context provider.
 *
 * <p>Spawners are registered from the block entity lifecycle through the
 * narrow {@code BlockEntity} mixin, never by scanning loaded chunks or all
 * entities. Membership comes only from {@code pack().currentMobs()}; an entity
 * recorded by more than one loaded spawner has no context and receives no
 * radius constraint. The provider never calls spawner mutation APIs.</p>
 */
public final class TrialSpawnerContextProvider implements ContextProvider {
    public static final String EVENT_TYPE = "trial_spawner";
    public static final TrialSpawnerContextProvider INSTANCE = new TrialSpawnerContextProvider();
    public static final double VANILLA_TRACKING_DISTANCE = 47.0D;
    public static final double HARD_CONSTRAINT_DISTANCE = 45.0D;
    private static final double VANILLA_TRACKING_DISTANCE_SQ =
            VANILLA_TRACKING_DISTANCE * VANILLA_TRACKING_DISTANCE;

    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private TrialSpawnerContextProvider() {
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    public static void register(ServerLevel level, TrialSpawnerBlockEntity spawner) {
        LEVELS.computeIfAbsent(level, ignored -> new LevelState())
                .spawners
                .putIfAbsent(spawner, new Entry(spawner));
    }

    public static void unregister(TrialSpawnerBlockEntity spawner) {
        Level level = spawner.getLevel();
        if (level instanceof ServerLevel serverLevel) {
            LevelState state = LEVELS.get(serverLevel);
            if (state != null) {
                state.spawners.remove(spawner);
                rebuildIndex(state);
            }
            return;
        }

        // setLevel(null) or a level already detached: clean every live level
        // without retaining the block entity anywhere.
        for (LevelState state : LEVELS.values()) {
            state.spawners.remove(spawner);
            rebuildIndex(state);
        }
    }

    @Override
    public List<EventContext> contextsFor(Mob mob) {
        TrialMemberContext context = memberContextOf(mob);
        return context == null ? List.of() : List.of(context);
    }

    @Override
    public List<ContextConstraint> constraintsFor(Mob mob) {
        TrialMemberContext context = memberContextOf(mob);
        if (context == null) {
            return List.of();
        }

        return List.of(new ContextConstraint(
                EVENT_TYPE,
                Vec3.atCenterOf(context.spawner().spawnerPos()),
                context.maxDistance()));
    }

    public static @Nullable TrialMemberContext memberContextOf(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || mob.isRemoved() || !mob.isAlive()) {
            return null;
        }

        LevelState state = LEVELS.get(level);
        if (state == null) {
            return null;
        }

        TrialMemberContext found = null;
        for (Entry entry : state.index.getOrDefault(mob.getUUID(), List.of())) {
            if (entry.snapshot == null || !isTrackedBy(mob, entry.snapshot.spawnerPos())) {
                continue;
            }

            if (found != null) {
                return null;
            }

            found = new TrialMemberContext(EVENT_TYPE, entry.epoch, entry.snapshot, HARD_CONSTRAINT_DISTANCE);
        }

        return found;
    }

    @Override
    public boolean deniesBrainActivation(Mob mob) {
        return hasAmbiguousMembership(mob);
    }

    public static boolean hasAmbiguousMembership(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || mob.isRemoved() || !mob.isAlive()) {
            return false;
        }

        LevelState state = LEVELS.get(level);
        if (state == null) {
            return false;
        }

        int matches = 0;
        for (Entry entry : state.index.getOrDefault(mob.getUUID(), List.of())) {
            if (entry.snapshot != null && isTrackedBy(mob, entry.snapshot.spawnerPos())) {
                if (++matches > 1) {
                    return true;
                }
            }
        }

        return false;
    }

    private static void rebuildIndex(LevelState state) {
        state.index.clear();
        for (Entry entry : state.spawners.values()) {
            if (entry.snapshot == null) {
                continue;
            }

            for (UUID member : entry.snapshot.currentMobs()) {
                state.index.computeIfAbsent(member, ignored -> new ArrayList<>()).add(entry);
            }
        }
    }

    public static @Nullable TrialSpawnerSnapshot snapshotAt(ServerLevel level, BlockPos pos) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return null;
        }

        for (Entry entry : state.spawners.values()) {
            if (entry.spawner.getBlockPos().equals(pos)) {
                return entry.snapshot;
            }
        }

        return null;
    }

    @Override
    public void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        Iterator<Map.Entry<TrialSpawnerBlockEntity, Entry>> iterator =
                state.spawners.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            TrialSpawnerBlockEntity spawner = entry.spawner;
            if (spawner.isRemoved() || spawner.getLevel() != level) {
                iterator.remove();
                continue;
            }

            try {
                TrialSpawnerSnapshot latest = readSnapshot(spawner);
                if (entry.snapshot == null) {
                    entry.snapshot = latest;
                    entry.epoch = 1;
                } else if (!entry.snapshot.equals(latest)) {
                    entry.snapshot = latest;
                    entry.epoch++;
                }
            } catch (RuntimeException exception) {
                iterator.remove();
                MobMind.LOGGER.debug(
                        "MobMind trial spawner context dropped at {}",
                        spawner.getBlockPos(),
                        exception);
            }
        }
        rebuildIndex(state);
    }

    @Override
    public void onLevelUnload(ServerLevel level) {
        LEVELS.remove(level);
    }

    private static boolean isTrackedBy(Mob mob, BlockPos spawnerPos) {
        return mob.isAlive()
                && !mob.isRemoved()
                && mob.blockPosition().distSqr(spawnerPos) <= VANILLA_TRACKING_DISTANCE_SQ;
    }

    private static TrialSpawnerSnapshot readSnapshot(TrialSpawnerBlockEntity blockEntity) {
        TrialSpawner spawner = blockEntity.getTrialSpawner();
        TrialSpawnerStateData.Packed packed = spawner.getStateData().pack();
        return new TrialSpawnerSnapshot(
                blockEntity.getBlockPos(),
                packed.currentMobs(),
                packed.detectedPlayers(),
                packed.cooldownEndsAt(),
                packed.nextMobSpawnsAt(),
                packed.totalMobsSpawned(),
                spawner.getState(),
                spawner.isOminous());
    }

    private static final class Entry {
        final TrialSpawnerBlockEntity spawner;
        @Nullable TrialSpawnerSnapshot snapshot;
        int epoch;

        Entry(TrialSpawnerBlockEntity spawner) {
            this.spawner = spawner;
        }
    }

    private static final class LevelState {
        final Map<TrialSpawnerBlockEntity, Entry> spawners = new IdentityHashMap<>();
        final Map<UUID, List<Entry>> index = new HashMap<>();
    }
}
