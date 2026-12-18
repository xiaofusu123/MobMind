package com.xiaofusu.modmind.nativeai;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.context.TrialMemberContext;

import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Breeze native-Brain adapter. The read-only context exposes the vanilla Brain
 * target/activity/pose and the BREEZE_* jump/shoot memories; the read-only
 * context path never writes memory, target, activity or pose. Only the
 * separately gated movement overlay may add bounded velocity under its
 * documented hard constraints.
 *
 * <p>The optional bounded movement overlay is allowed only when the Breeze is
 * a uniquely owned member of a loaded trial spawner and every supplied hard
 * constraint still contains the Breeze. Without that read-only membership
 * context the overlay cannot prove it is safe, so only read-only context is
 * active and the native Brain keeps moving the Breeze.</p>
 */
public final class BreezeNativeProfile implements NativeBrainProfile {
    @Override
    public boolean supportsContextConstraints() {
        return true;
    }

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

        TrialMemberContext trial = context.trialMember();
        if (trial == null) {
            return false;
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        if (constraints.isEmpty()) {
            return false;
        }

        Vec3 spawnerCenter = Vec3.atCenterOf(trial.spawner().spawnerPos());
        double maxDistanceSq = trial.maxDistance() * trial.maxDistance();
        if (mob.position().distanceToSqr(spawnerCenter) > maxDistanceSq) {
            return false;
        }

        for (ContextConstraint constraint : constraints) {
            if (!constraint.allows(mob.position())) {
                return false;
            }
        }

        return true;
    }
}
