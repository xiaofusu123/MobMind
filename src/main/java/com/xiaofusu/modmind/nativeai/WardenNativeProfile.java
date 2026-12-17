package com.xiaofusu.modmind.nativeai;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Warden native-Brain adapter: read-only context only. It exposes the Brain
 * target/activity, anger level, pose and the vanilla warden memories
 * (ATTACK_TARGET/ROAR_TARGET/anger/vibration/emerge/dig/sonic boom). It never
 * moves the entity, never requests a path and never writes memory, anger, pose
 * or target. The shared native manager also never installs a GoalSelector
 * host or disables Goal flags for this profile.
 */
public final class WardenNativeProfile implements NativeBrainProfile {
    @Override
    public boolean enabled() {
        return MobMindConfig.ENABLE_WARDEN.getAsBoolean();
    }

    @Override
    public NativeBrainContext read(Mob mob) {
        return NativeBrainContext.capture(mob);
    }

    @Override
    public boolean canApplyOverlay(Mob mob, @Nullable NativeBrainContext context) {
        // Warden is strictly read-only: no movement overlay or path requests.
        return false;
    }
}
