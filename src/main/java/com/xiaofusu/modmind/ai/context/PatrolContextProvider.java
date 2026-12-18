package com.xiaofusu.modmind.ai.context;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.PatrollingMonster;
import net.minecraft.world.entity.raid.Raider;
import org.jspecify.annotations.Nullable;

/**
 * Read-only patrol context. Patrol never authorizes roles; when a raid is
 * active the raid context takes precedence and the {@code activeRaid} flag lets
 * callers reject the patrol context without clearing the raid context.
 */
public final class PatrolContextProvider implements ContextProvider {
    public static final String EVENT_TYPE = "patrol";
    public static final PatrolContextProvider INSTANCE = new PatrolContextProvider();

    private record Signature(
            boolean patrolling,
            boolean patrolLeader,
            @Nullable BlockPos patrolTarget,
            boolean canJoinPatrol,
            boolean activeRaid) {
    }

    private record Tracked(int epoch, Signature signature) {
    }

    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private PatrolContextProvider() {
    }

    @Override
    public String eventType() {
        return EVENT_TYPE;
    }

    @Override
    public List<EventContext> contextsFor(Mob mob) {
        if (!(mob instanceof PatrollingMonster monster)) {
            return List.of();
        }

        PatrolEventContext context = contextOf(monster);
        return context == null ? List.of() : List.of(context);
    }

    public static @Nullable PatrolEventContext contextOf(PatrollingMonster monster) {
        if (!(monster.level() instanceof ServerLevel level) || !monster.isPatrolling()) {
            if (monster.level() instanceof ServerLevel level) {
                LevelState state = LEVELS.get(level);
                if (state != null) {
                    state.tracked.remove(monster);
                }
            }
            return null;
        }

        boolean activeRaid = monster instanceof Raider raider && raider.hasActiveRaid();
        Signature signature = new Signature(
                true,
                monster.isPatrolLeader(),
                monster.getPatrolTarget(),
                monster.canJoinPatrol(),
                activeRaid);
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        Tracked previous = state.tracked.get(monster);
        int epoch = previous == null
                ? 1
                : previous.signature().equals(signature) ? previous.epoch() : previous.epoch() + 1;
        if (previous == null || !previous.signature().equals(signature)) {
            state.tracked.put(monster, new Tracked(epoch, signature));
        }

        return new PatrolEventContext(
                EVENT_TYPE,
                epoch,
                true,
                signature.patrolLeader(),
                signature.patrolTarget(),
                signature.canJoinPatrol(),
                signature.activeRaid());
    }

    @Override
    public void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        state.tracked.entrySet().removeIf(entry -> {
            PatrollingMonster monster = entry.getKey();
            return monster.isRemoved() || monster.level() != level || !monster.isPatrolling();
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
        final Map<PatrollingMonster, Tracked> tracked = new IdentityHashMap<>();
    }
}
