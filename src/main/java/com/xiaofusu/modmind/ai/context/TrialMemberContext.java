package com.xiaofusu.modmind.ai.context;

/**
 * Membership context for one uniquely owned trial-spawner member. The hard
 * distance is the documented 45-block safety margin below vanilla's 47-block
 * tracking removal.
 */
public record TrialMemberContext(
        String eventType,
        int epoch,
        TrialSpawnerSnapshot spawner,
        double maxDistance) implements EventContext {
}
