package com.xiaofusu.modmind.ai.context;

import java.util.UUID;

import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Read-only snapshot of one raider's active raid context. The leader is always
 * the wave leader from {@link Raid#getLeader(int)}, never a banner or appearance
 * heuristic.
 */
public record RaidEventContext(
        String eventType,
        int epoch,
        Raid raid,
        int wave,
        @Nullable Raider leader,
        boolean leaderAlive,
        boolean active,
        boolean stopped,
        boolean over,
        boolean betweenWaves,
        boolean firstWaveSpawned,
        boolean started,
        int groupsSpawned,
        int totalRaidersAlive,
        Vec3 center,
        @Nullable UUID targetId,
        boolean targetAlive) implements EventContext {
}
