package com.xiaofusu.modmind.ai.context;

import java.util.List;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;

/**
 * Read-only event context plugin. Providers only observe vanilla state; they
 * never select targets, write entity state, or change event state.
 */
public interface ContextProvider {
    String eventType();

    default List<EventContext> contextsFor(Mob mob) {
        return List.of();
    }

    default List<ContextConstraint> constraintsFor(Mob mob) {
        return List.of();
    }

    /**
     * True when the event's membership is ambiguous and the Brain must not
     * take over. This is distinct from a radius constraint: ambiguous trial
     * ownership forbids takeover but must not impose either spawner's radius.
     */
    default boolean deniesBrainActivation(Mob mob) {
        return false;
    }

    default void onLevelTick(ServerLevel level) {
    }

    default void onEntityLeave(ServerLevel level, Mob mob) {
    }

    default void onLevelUnload(ServerLevel level) {
    }
}
