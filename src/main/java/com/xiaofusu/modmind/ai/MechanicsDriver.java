package com.xiaofusu.modmind.ai;

/**
 * Restores one vanilla mechanic that a disabled Goal used to provide. Drivers
 * run inside the Brain host before navigation and MoveControl output.
 */
public interface MechanicsDriver {
    default void start() {
    }

    default void stop() {
    }

    void tick();
}
