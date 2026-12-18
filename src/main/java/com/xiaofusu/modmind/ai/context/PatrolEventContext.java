package com.xiaofusu.modmind.ai.context;

import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;

/** Read-only patrol state; it never grants a role or overrides an active raid. */
public record PatrolEventContext(
        String eventType,
        int epoch,
        boolean patrolling,
        boolean patrolLeader,
        @Nullable BlockPos patrolTarget,
        boolean canJoinPatrol,
        boolean activeRaid) implements EventContext {
}
