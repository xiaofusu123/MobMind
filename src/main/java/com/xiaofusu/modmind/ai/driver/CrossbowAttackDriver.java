package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.RangedCrossbowAttackGoal;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of {@code RangedCrossbowAttackGoal(this, 1.0, 8.0F)}. It preserves
 * the 8 block attack radius, charge duration read from the crossbow/entity,
 * 20 + rand(20) post-charge delay, 1-2 second path delay, movement speed
 * switching and LOS rules. Target selection remains vanilla; this driver
 * never picks a target.
 */
public final class CrossbowAttackDriver implements MechanicsDriver {
    private enum CrossbowState {
        UNCHARGED,
        CHARGING,
        CHARGED,
        READY_TO_ATTACK
    }

    private static final double SPEED_MODIFIER = 1.0D;
    private static final double ATTACK_RADIUS_SQ = 8.0D * 8.0D;

    private final Pillager mob;
    private CrossbowState crossbowState = CrossbowState.UNCHARGED;
    private int seeTime;
    private int attackDelay;
    private int updatePathDelay;
    private @Nullable UUID lastTargetId;
    private int lastRoleEpoch;

    public CrossbowAttackDriver(Pillager mob) {
        this.mob = mob;
    }

    @Override
    public void start() {
        this.mob.setAggressive(false);
        this.cancelCharge();
        this.resetState();
        this.lastTargetId = this.mob.getTarget() != null ? this.mob.getTarget().getUUID() : null;
        this.lastRoleEpoch = 0;
    }

    @Override
    public void stop() {
        this.mob.setAggressive(false);
        this.cancelCharge();
        this.resetState();
        this.lastTargetId = null;
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || target.level() != this.mob.level()) {
            this.cancelCharge();
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.cancelCharge();
            this.resetState();
            this.lastTargetId = targetId;
            this.mob.getNavigation().stop();
        }

        boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
        RaidRoleService.Role role = RaidRoleService.roleOf(this.mob);
        if (role != null && role.epoch() != this.lastRoleEpoch) {
            this.lastRoleEpoch = role.epoch();
            this.updatePathDelay = 0;
            if (!this.mob.isUsingItem() && !this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        }
        boolean wasSeeing = this.seeTime > 0;
        if (hasLineOfSight != wasSeeing) {
            this.seeTime = 0;
        }

        if (hasLineOfSight) {
            this.seeTime++;
        } else {
            this.seeTime--;
        }

        double distanceSq = this.mob.distanceToSqr(target);
        boolean shouldApproach = (distanceSq > ATTACK_RADIUS_SQ || this.seeTime < 5)
                && this.attackDelay == 0;
        boolean holdRange = role != null && role.kind() == RaidRoleKind.HOLD_RANGE;
        if (holdRange) {
            shouldApproach = (distanceSq > ATTACK_RADIUS_SQ || !hasLineOfSight)
                    && this.attackDelay == 0;
        }
        Vec3 squadAnchor = holdRange
                ? RaidSquadService.supportAnchor(this.mob, target, 8.0D)
                : null;
        boolean followSquad = holdRange
                && squadAnchor != null
                && distanceSq <= ATTACK_RADIUS_SQ
                && hasLineOfSight
                && this.attackDelay == 0;
        if (followSquad) {
            this.updatePathDelay--;
            if (this.updatePathDelay <= 0) {
                SafeMovement.moveToPoint(
                        this.mob,
                        squadAnchor.x,
                        squadAnchor.y,
                        squadAnchor.z,
                        this.canRun() ? SPEED_MODIFIER : SPEED_MODIFIER * 0.5D,
                        squadAnchor);
                this.updatePathDelay = RangedCrossbowAttackGoal.PATHFINDING_DELAY_RANGE.sample(this.mob.getRandom());
            }
        } else if (shouldApproach) {
            this.updatePathDelay--;
            if (this.updatePathDelay <= 0) {
                SafeMovement.moveToTarget(
                        this.mob,
                        target,
                        this.canRun() ? SPEED_MODIFIER : SPEED_MODIFIER * 0.5D,
                        SafeMovement.TargetPolicy.ranged(8.0D));
                this.updatePathDelay = RangedCrossbowAttackGoal.PATHFINDING_DELAY_RANGE.sample(this.mob.getRandom());
            }
        } else {
            this.updatePathDelay = 0;
            this.mob.getNavigation().stop();
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (this.crossbowState == CrossbowState.UNCHARGED) {
            if (!shouldApproach) {
                this.mob.startUsingItem(ProjectileUtil.getWeaponHoldingHand(
                        this.mob,
                        item -> item instanceof CrossbowItem));
                this.crossbowState = CrossbowState.CHARGING;
                this.mob.setChargingCrossbow(true);
            }
        } else if (this.crossbowState == CrossbowState.CHARGING) {
            if (!this.mob.isUsingItem()) {
                this.crossbowState = CrossbowState.UNCHARGED;
            }

            int useTicks = this.mob.getTicksUsingItem();
            ItemStack useItem = this.mob.getUseItem();
            if (useTicks >= CrossbowItem.getChargeDuration(useItem, this.mob)) {
                this.mob.releaseUsingItem();
                this.crossbowState = CrossbowState.CHARGED;
                this.attackDelay = 20 + this.mob.getRandom().nextInt(20);
                this.mob.setChargingCrossbow(false);
            }
        } else if (this.crossbowState == CrossbowState.CHARGED) {
            this.attackDelay--;
            if (this.attackDelay == 0) {
                this.crossbowState = CrossbowState.READY_TO_ATTACK;
            }
        } else if (this.crossbowState == CrossbowState.READY_TO_ATTACK && hasLineOfSight) {
            this.mob.performRangedAttack(target, 1.0F);
            this.crossbowState = CrossbowState.UNCHARGED;
        }
    }

    /**
     * Cancel loading/loaded state so a takeover or interruption can never
     * fire an older, partially charged shot. A full vanilla charge cycle is
     * required afterwards.
     */
    public void cancelCharge() {
        if (this.mob.isUsingItem()) {
            this.mob.stopUsingItem();
        }

        this.mob.setChargingCrossbow(false);
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = this.mob.getItemInHand(hand);
            if (stack.getItem() instanceof CrossbowItem
                    && stack.has(DataComponents.CHARGED_PROJECTILES)) {
                stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
            }
        }
    }

    private boolean canRun() {
        return this.crossbowState == CrossbowState.UNCHARGED;
    }

    private void resetState() {
        this.crossbowState = CrossbowState.UNCHARGED;
        this.seeTime = 0;
        this.attackDelay = 0;
        this.updatePathDelay = 0;
    }
}
