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
     * Overlay is only allowed when the adapter's documented exclusion gates all
     * pass. Read-only context stays available even when this returns false.
     */
    boolean canApplyOverlay(Mob mob, NativeBrainContext context);
}
