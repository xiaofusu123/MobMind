package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.SafeMovement;

import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of the vanilla {@code RangedBowAttackGoal} used by Skeleton,
 * Stray, Bogged and Parched. Every number (15 block radius, 20 tick draw,
 * see-time thresholds, strafing values and flip probability) comes from the
 * vanilla goal. The minimum attack interval is read from the concrete
 * AbstractSkeleton (20/40 or 50/70), never hard-coded per type.
 */
public final class BowAttackDriver implements MechanicsDriver {
    private static final double SPEED_MODIFIER = 1.0D;
    private static final float ATTACK_RADIUS = 15.0F;
    private static final int ATTACK_RADIUS_SQ = (int)(ATTACK_RADIUS * ATTACK_RADIUS);
    private static final int DRAW_TIME = 20;

    private final AbstractSkeleton mob;
    private final SightStance sightStance;
    private int attackTime = -1;
    private int seeTime;
    private boolean strafingClockwise;
    private boolean strafingBackwards;
    private int strafingTime = -1;
    private @Nullable UUID lastTargetId;

    public BowAttackDriver(AbstractSkeleton mob) {
        this.mob = mob;
        this.sightStance = new SightStance(mob);
    }

    @Override
    public void start() {
        // Takeover cancels an in-progress draw and restarts a complete cycle:
        // minimum attack interval first, then the 20 tick draw.
        this.attackTime = this.attackInterval();
        this.seeTime = 0;
        this.strafingTime = -1;
        this.lastTargetId = null;
        this.sightStance.cancel();
        this.mob.stopUsingItem();
        this.mob.setAggressive(true);
    }

    @Override
    public void stop() {
        this.mob.setAggressive(false);
        this.seeTime = 0;
        this.attackTime = -1;
        this.strafingTime = -1;
        this.lastTargetId = null;
        this.sightStance.cancel();
        this.mob.stopUsingItem();
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || target.isRemoved()
                || target.level() != this.mob.level()) {
            this.sightStance.cancel();
            this.mob.stopUsingItem();
            return;
        }

        int interval = this.attackInterval();
        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.lastTargetId = targetId;
            this.seeTime = 0;
            this.attackTime = interval;
            this.strafingTime = -1;
            this.sightStance.cancel();
            this.mob.stopUsingItem();
            if (!this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        }

        double distanceSq = this.mob.distanceToSqr(target.getX(), target.getY(), target.getZ());
        boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
        boolean wasSeeing = this.seeTime > 0;
        if (hasLineOfSight != wasSeeing) {
            this.seeTime = 0;
        }

        if (hasLineOfSight) {
            this.seeTime++;
        } else {
            this.seeTime--;
        }

        boolean stanceActive = this.sightStance.tick(target, hasLineOfSight, this.seeTime);
        if (stanceActive) {
            this.strafingTime = -1;
        } else if (!(distanceSq > ATTACK_RADIUS_SQ) && this.seeTime >= 20) {
            this.mob.getNavigation().stop();
            this.strafingTime++;
        } else {
            SafeMovement.moveToTarget(
                    this.mob,
                    target,
                    SPEED_MODIFIER,
                    SafeMovement.TargetPolicy.ranged(ATTACK_RADIUS));
            this.strafingTime = -1;
        }

        if (this.strafingTime >= 20) {
            if (this.mob.getRandom().nextFloat() < 0.3F) {
                this.strafingClockwise = !this.strafingClockwise;
            }

            if (this.mob.getRandom().nextFloat() < 0.3F) {
                this.strafingBackwards = !this.strafingBackwards;
            }

            this.strafingTime = 0;
        }

        if (this.strafingTime > -1) {
            if (distanceSq > ATTACK_RADIUS_SQ * 0.75F) {
                this.strafingBackwards = false;
            } else if (distanceSq < ATTACK_RADIUS_SQ * 0.25F) {
                this.strafingBackwards = true;
            }

            this.mob.getMoveControl().strafe(
                    this.strafingBackwards ? -0.5F : 0.5F,
                    this.strafingClockwise ? 0.5F : -0.5F);
            if (this.mob.getControlledVehicle() instanceof Mob vehicle) {
                vehicle.lookAt(target, 30.0F, 30.0F);
            }

            this.mob.lookAt(target, 30.0F, 30.0F);
        } else {
            this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }

        if (this.mob.isUsingItem()) {
            if (!hasLineOfSight && this.seeTime < -60) {
                this.mob.stopUsingItem();
            } else if (hasLineOfSight) {
                int useTicks = this.mob.getTicksUsingItem();
                if (useTicks >= DRAW_TIME) {
                    this.mob.stopUsingItem();
                    this.mob.performRangedAttack(target, BowItem.getPowerForTime(useTicks));
                    this.attackTime = interval;
                }
            }
        } else if (--this.attackTime <= 0 && this.seeTime >= -60) {
            this.mob.startUsingItem(ProjectileUtil.getWeaponHoldingHand(
                    this.mob,
                    item -> item instanceof BowItem));
        }
    }

    private int attackInterval() {
        return this.mob.level().getDifficulty() == Difficulty.HARD
                ? this.mob.getHardAttackInterval()
                : this.mob.getAttackInterval();
    }
}
