package com.xiaofusu.modmind.nativeai;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.schedule.Activity;

public final class HoglinNativeProfile implements NativeBrainProfile {
    @Override
    public boolean supportsContextConstraints() {
        return true;
    }

    @Override
    public NativeBrainContext read(Mob mob) {
        return NativeBrainContext.capture(mob);
    }

    @Override
    public boolean canApplyOverlay(Mob mob, NativeBrainContext context) {
        if (!MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean()) {
            return false;
        }

        if (context.baby()
                || context.converting()
                || context.leashed()
                || context.passenger()
                || context.vehicle()
                || context.breedTarget()
                || context.inLove()
                || context.avoidTarget()
                || context.activity() == Activity.AVOID) {
            return false;
        }

        return true;
    }
}
