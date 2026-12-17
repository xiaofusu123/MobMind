package com.xiaofusu.modmind.nativeai;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Creaking native-Brain adapter: read-only context only. It exposes the Brain
 * target/activity, CAN_MOVE/IS_ACTIVE/IS_TEARING_DOWN/HOME_POS state, heart
 * protection (read-only {@code CreakingHeartBlockEntity.isProtector}) and the
 * attack cooldown memory. It never calls activate/deactivate/tearDown, never
 * writes CAN_MOVE or HOME_POS, never moves the entity and never requests a
 * path.
 */
public final class CreakingNativeProfile implements NativeBrainProfile {
    @Override
    public boolean enabled() {
        return MobMindConfig.ENABLE_CREAKING.getAsBoolean();
    }

    @Override
    public NativeBrainContext read(Mob mob) {
        return NativeBrainContext.capture(mob);
    }

    @Override
    public boolean canApplyOverlay(Mob mob, @Nullable NativeBrainContext context) {
        // Creaking is strictly read-only: no movement overlay or path requests.
        return false;
    }
}
