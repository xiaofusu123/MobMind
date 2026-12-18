package com.xiaofusu.modmind.nativeai;

import net.minecraft.world.entity.Mob;

public interface NativeBrainProfile {
    /**
     * Per-profile server switch. A disabled profile keeps its entity entirely
     * vanilla and drops any cached read-only context.
     */
    default boolean enabled() {
        return true;
    }

    NativeBrainContext read(Mob mob);

    /**
     * Whether this adapter's movement is covered by the event hard-constraint
     * guard. Breeze/Piglin/Hoglin use bounded velocity movement and opt in;
     * strictly read-only Warden/Creaking keep the default false.
     */
    default boolean supportsContextConstraints() {
        return false;
    }

    /**
     * Overlay is only allowed when the adapter's documented exclusion gates all
     * pass. Read-only context stays available even when this returns false.
     */
    boolean canApplyOverlay(Mob mob, NativeBrainContext context);
}
