package com.xiaofusu.modmind.nativeai;

import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

final class NativeBrainAgent {
    final Mob mob;
    final NativeBrainProfile profile;
    @Nullable NativeBrainContext context;

    NativeBrainAgent(Mob mob, NativeBrainProfile profile) {
        this.mob = mob;
        this.profile = profile;
    }
}
