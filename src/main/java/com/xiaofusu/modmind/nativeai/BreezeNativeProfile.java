package com.xiaofusu.modmind.nativeai;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import org.jspecify.annotations.Nullable;

/**
 * Breeze native-Brain adapter. The read-only context exposes the vanilla Brain
 * target/activity/pose and the BREEZE_* jump/shoot memories; the adapter never
 * writes memory, target, activity, pose or velocity.
 *
 * <p>The optional bounded movement overlay is intentionally kept off for the
 * Breeze: trial-spawner membership is a read-only event context that this batch
 * does not implement, and the profile plan requires the 45 block trial hard
 * constraint before any overlay may move a member. Without that context the
 * overlay cannot prove it is safe, so only read-only context is active.</p>
 */
public final class BreezeNativeProfile implements NativeBrainProfile {
    @Override
    public boolean enabled() {
        return MobMindConfig.ENABLE_BREEZE.getAsBoolean();
    }

    @Override
    public NativeBrainContext read(Mob mob) {
        return NativeBrainContext.capture(mob);
    }

    @Override
    public boolean canApplyOverlay(Mob mob, @Nullable NativeBrainContext context) {
        if (context == null || !MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean()) {
            return false;
        }

        if (context.pose() != Pose.STANDING
                || context.breezeJumpTarget()
                || context.breezeJumpCooldown()
                || context.breezeJumpInhaling()
                || context.breezeShoot()
                || context.breezeShootCharging()
                || context.breezeShootRecovering()
                || context.breezeShootCooldown()) {
            return false;
        }

        if (context.passenger()
                || context.vehicle()
                || context.leashed()
                || mob.isInWater()
                || mob.hasEffect(MobEffects.LEVITATION)) {
            return false;
        }

        // Trial spawner membership / spawnerPos is not available in this
        // batch (events are out of scope), so the 45 block constraint cannot
        // be guaranteed. See the class comment.
        return false;
    }
}
