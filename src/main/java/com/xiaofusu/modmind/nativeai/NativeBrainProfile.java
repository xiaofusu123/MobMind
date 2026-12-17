package com.xiaofusu.modmind.nativeai;

import net.minecraft.world.entity.Mob;

public interface NativeBrainProfile {
    NativeBrainContext read(Mob mob);

    /**
     * Overlay is only allowed when the adapter's documented exclusion gates all
     * pass. Read-only context stays available even when this returns false.
     */
    boolean canApplyOverlay(Mob mob, NativeBrainContext context);
}
