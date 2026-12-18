package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Illusioner;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of {@code RangedBowAttackGoal(this, 0.5, 20, 15.0F)} for the
 * Illusioner. Casting and Creaking avoidance are coordinated by
 * {@link IllusionerCombatDriver}; this driver owns only the bow cycle and its
 * strafing movement. Target selection stays vanilla.
 */
public final class IllusionerBowDriver implements MechanicsDriver {
    private static final double SPEED_MODIFIER = 0.5D;
    private static final int ATTACK_INTERVAL = 20;
    private static final int DRAW_TIME = 20;
    private static final double ATTACK_RADIUS_SQ = 15.0D * 15.0D;

    private final Illusioner mob;
    private int attackTime = -1;
    private int seeTime;
    private boolean strafingClockwise;
    private boolean strafingBackwards;
    private int strafingTime = -1;
    private @Nullable UUID lastTargetId;

    public IllusionerBowDriver(Illusioner mob) {
        this.mob = mob;
    }

    @Override
    public void start() {
        this.mob.setAggressive(true);
        this.mob.stopUsingItem();
        this.seeTime = 0;
        this.attackTime = ATTACK_INTERVAL;
        this.strafingTime = -1;
        this.lastTargetId = this.mob.getTarget() != null ? this.mob.getTarget().getUUID() : null;
    }

    @Override
    public void stop() {
        this.mob.setAggressive(false);
        this.mob.stopUsingItem();
        this.seeTime = 0;
        this.attackTime = -1;
        this.strafingTime = -1;
        this.lastTargetId = null;
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || target.level() != this.mob.level()) {
            this.mob.stopUsingItem();
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.lastTargetId = targetId;
            this.mob.stopUsingItem();
            this.seeTime = 0;
            this.attackTime = ATTACK_INTERVAL;
            this.strafingTime = -1;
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

        boolean inRange = !(distanceSq > ATTACK_RADIUS_SQ) && this.seeTime >= 20;
        Vec3 anchor = inRange
                ? RaidSquadService.supportAnchor(this.mob, target, 15.0D)
                : null;
        if (inRange && anchor == null) {
            this.mob.getNavigation().stop();
            this.strafingTime++;
        } else if (inRange) {
            SafeMovement.moveToPoint(
                    this.mob,
                    anchor.x,
                    anchor.y,
                    anchor.z,
                    SPEED_MODIFIER,
                    anchor);
            this.strafingTime = -1;
        } else {
            SafeMovement.moveToTarget(
                    this.mob,
                    target,
                    SPEED_MODIFIER,
                    SafeMovement.TargetPolicy.ranged(15.0D));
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
            if (distanceSq > ATTACK_RADIUS_SQ * 0.75D) {
                this.strafingBackwards = false;
            } else if (distanceSq < ATTACK_RADIUS_SQ * 0.25D) {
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
                    this.attackTime = ATTACK_INTERVAL;
                }
            }
        } else if (--this.attackTime <= 0 && this.seeTime >= -60) {
            this.mob.startUsingItem(ProjectileUtil.getWeaponHoldingHand(
                    this.mob,
                    item -> item instanceof BowItem));
        }
    }

}
