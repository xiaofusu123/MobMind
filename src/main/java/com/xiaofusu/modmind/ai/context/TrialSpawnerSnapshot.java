package com.xiaofusu.modmind.ai.context;

import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerState;

/**
 * Immutable copy of {@code TrialSpawnerStateData.pack()} and the public state
 * getters. The sets are vanilla copies, not a fabricated member tag.
 */
public record TrialSpawnerSnapshot(
        BlockPos spawnerPos,
        Set<UUID> currentMobs,
        Set<UUID> detectedPlayers,
        long cooldownEndsAt,
        long nextMobSpawnsAt,
        int totalMobsSpawned,
        TrialSpawnerState state,
        boolean ominous) {
}
