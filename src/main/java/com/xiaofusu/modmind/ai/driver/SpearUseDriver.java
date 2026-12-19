package com.xiaofusu.modmind.ai.driver;

import java.util.Optional;
import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of the vanilla {@code SpearUseGoal} for Zombie-family mobs whose
 * MOVE/LOOK goals are owned by the Brain. It reproduces charging, the
 * reposition point, the flee limit and the vanilla item-use calls; it never
 * changes attack distance, charge duration or cooldown.
 */
public final class SpearUseDriver implements MechanicsDriver {
    private static final double MAX_FLEEING_TIME = Mth.positiveCeilDiv(100, 2);

    private final Monster mob;
    private final double speedModifierWhenCharging;
    private final double speedModifierWhenRepositioning;
    private final float approachDistanceSq;
    private final float targetInRangeRadiusSq;
    private int engageTime = -1;
    private int fleeingTime = -1;
    private @Nullable Vec3 awayPos;
    private boolean done;
    private @Nullable UUID lastTargetId;

    public SpearUseDriver(
            Monster mob,
            double speedModifierWhenCharging,
            double speedModifierWhenRepositioning,
            float attackRadius,
            float targetInRange) {
        this.mob = mob;
        this.speedModifierWhenCharging = speedModifierWhenCharging;
        this.speedModifierWhenRepositioning = speedModifierWhenRepositioning;
        this.approachDistanceSq = attackRadius * attackRadius;
        this.targetInRangeRadiusSq = targetInRange * targetInRange;
    }

    @Override
    public void start() {
        // Brain takeover cancels an in-progress spear use and starts a fresh
        // vanilla cycle; the old goal's private state is not inherited.
        this.mob.stopUsingItem();
        this.resetState();
        this.lastTargetId = null;
        this.mob.setAggressive(true);
    }

    @Override
    public void stop() {
        if (!this.mob.isPassenger()) {
            this.mob.getNavigation().stop();
        }
        this.mob.setAggressive(false);
        this.resetState();
        this.lastTargetId = null;
        this.mob.stopUsingItem();
    }

    @Override
    public void tick() {
        if (!AiTickClock.isFullAiTick(this.mob)) {
            return;
        }

        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || !this.ableToAttack()) {
            this.mob.setAggressive(false);
            this.resetState();
            this.lastTargetId = null;
            this.mob.stopUsingItem();
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            // Target changes cancel the old charge and repositioning plan.
            this.lastTargetId = targetId;
            this.mob.stopUsingItem();
            this.resetState();
            this.mob.setAggressive(true);
        }

        if (this.done) {
            // Vanilla stops and immediately restarts SpearUseGoal after a
            // completed cycle; reproduce the restart without a tick gap.
            this.resetState();
            this.mob.setAggressive(true);
        }

        double distanceSq = this.mob.distanceToSqr(target.getX(), target.getY(), target.getZ());
        Entity rootVehicle = this.mob.getRootVehicle();
        float vehicleSpeed = 1.0F;
        if (rootVehicle instanceof Mob rootMob) {
            vehicleSpeed = rootMob.chargeSpeedModifier();
        }

        int passengerOffset = this.mob.isPassenger() ? 2 : 0;
        this.mob.lookAt(target, 30.0F, 30.0F);
        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);

        if (this.engageTime < 0) {
            if (distanceSq > this.approachDistanceSq) {
                this.mob.getNavigation().moveTo(
                        target,
                        vehicleSpeed * this.speedModifierWhenRepositioning);
                return;
            }

            this.engageTime = this.getKineticWeaponUseDuration();
            this.mob.startUsingItem(InteractionHand.MAIN_HAND);
        }

        if (this.tickAndCheckEngagement()) {
            this.mob.stopUsingItem();
            double distance = Math.sqrt(distanceSq);
            this.awayPos = LandRandomPos.getPosAway(
                    this.mob,
                    Math.max(0.0D, 9.0D + passengerOffset - distance),
                    Math.max(1.0D, 11.0D + passengerOffset - distance),
                    7,
                    target.position());
            this.fleeingTime = 1;
        }

        if (this.tickAndCheckFleeing()) {
            return;
        }

        if (this.awayPos != null) {
            this.mob.getNavigation().moveTo(
                    this.awayPos.x,
                    this.awayPos.y,
                    this.awayPos.z,
                    vehicleSpeed * this.speedModifierWhenRepositioning);
            if (this.mob.getNavigation().isDone()) {
                if (this.fleeingTime > 0) {
                    this.done = true;
                    return;
                }

                this.awayPos = null;
            }
        } else {
            this.mob.getNavigation().moveTo(target, vehicleSpeed * this.speedModifierWhenCharging);
            if (distanceSq < this.targetInRangeRadiusSq || this.mob.getNavigation().isDone()) {
                double distance = Math.sqrt(distanceSq);
                this.awayPos = LandRandomPos.getPosAway(
                        this.mob,
                        6.0D + passengerOffset - distance,
                        7.0D + passengerOffset - distance,
                        7,
                        target.position());
            }
        }
    }

    private boolean ableToAttack() {
        return this.mob.getTarget() != null
                && this.mob.getMainHandItem().has(DataComponents.KINETIC_WEAPON);
    }

    private int getKineticWeaponUseDuration() {
        int duration = Optional.ofNullable(this.mob.getMainHandItem().get(DataComponents.KINETIC_WEAPON))
                .map(KineticWeapon::computeDamageUseDuration)
                .orElse(0);
        return Mth.positiveCeilDiv(duration, 2);
    }

    private boolean tickAndCheckEngagement() {
        if (this.engageTime > 0) {
            this.engageTime--;
            return this.engageTime == 0;
        }

        return false;
    }

    private boolean tickAndCheckFleeing() {
        if (this.fleeingTime > 0) {
            this.fleeingTime++;
            if (this.fleeingTime > MAX_FLEEING_TIME) {
                this.done = true;
                return true;
            }
        }

        return false;
    }

    private void resetState() {
        this.engageTime = -1;
        this.fleeingTime = -1;
        this.awayPos = null;
        this.done = false;
    }
}
