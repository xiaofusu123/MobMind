package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Drowned;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of Drowned's {@code DrownedTridentAttackGoal}, which extends
 * {@code RangedAttackGoal} with a fixed 40 tick interval and 10 block radius.
 * Throwing, item handling, damage and sound stay in the vanilla
 * {@code performRangedAttack} call.
 */
public final class DrownedTridentDriver implements MechanicsDriver {
    private static final int ATTACK_INTERVAL = 40;
    private static final float ATTACK_RADIUS = 10.0F;
    private static final float ATTACK_RADIUS_SQ = ATTACK_RADIUS * ATTACK_RADIUS;

    private final Drowned drowned;
    private int attackTime;
    private int seeTime;
    private @Nullable UUID lastTargetId;

    public DrownedTridentDriver(Drowned drowned) {
        this.drowned = drowned;
    }

    @Override
    public void start() {
        this.attackTime = ATTACK_INTERVAL;
        this.seeTime = 0;
        this.lastTargetId = null;
        this.drowned.stopUsingItem();
        if (!this.hasValidTarget()) {
            this.drowned.setAggressive(false);
            return;
        }
        this.drowned.setAggressive(true);
        this.drowned.startUsingItem(InteractionHand.MAIN_HAND);
    }

    @Override
    public void stop() {
        this.attackTime = -1;
        this.seeTime = 0;
        this.lastTargetId = null;
        this.drowned.stopUsingItem();
        this.drowned.setAggressive(false);
    }

    @Override
    public void tick() {
        LivingEntity target = this.drowned.getTarget();
        if (target == null || !target.isAlive() || target.isRemoved()
                || target.level() != this.drowned.level()) {
            this.drowned.stopUsingItem();
            this.drowned.setAggressive(false);
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            // A target change cancels the previous throw schedule.
            this.lastTargetId = targetId;
            this.attackTime = ATTACK_INTERVAL;
            this.seeTime = 0;
            this.drowned.stopUsingItem();
            this.drowned.startUsingItem(InteractionHand.MAIN_HAND);
        }

        double distanceSq = this.drowned.distanceToSqr(target.getX(), target.getY(), target.getZ());
        boolean hasLineOfSight = this.drowned.getSensing().hasLineOfSight(target);
        if (hasLineOfSight) {
            this.seeTime++;
        } else {
            this.seeTime = 0;
        }

        if (!(distanceSq > ATTACK_RADIUS_SQ) && this.seeTime >= 5) {
            this.drowned.getNavigation().stop();
        } else {
            this.drowned.getNavigation().moveTo(target, 1.0D);
        }

        this.drowned.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (--this.attackTime == 0) {
            if (!hasLineOfSight) {
                return;
            }

            float distanceFactor = (float)Math.sqrt(distanceSq) / ATTACK_RADIUS;
            this.drowned.performRangedAttack(target, Mth.clamp(distanceFactor, 0.1F, 1.0F));
            this.attackTime = Mth.floor(distanceFactor * (ATTACK_INTERVAL - ATTACK_INTERVAL) + ATTACK_INTERVAL);
        } else if (this.attackTime < 0) {
            this.attackTime = Mth.floor(Mth.lerp(
                    Math.sqrt(distanceSq) / ATTACK_RADIUS,
                    ATTACK_INTERVAL,
                    ATTACK_INTERVAL));
        }
    }

    private boolean hasValidTarget() {
        LivingEntity target = this.drowned.getTarget();
        return target != null
                && target.isAlive()
                && !target.isRemoved()
                && target.level() == this.drowned.level();
    }
}
