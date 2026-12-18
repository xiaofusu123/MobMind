package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.goal.WitchHealTargetGoal;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of {@code RangedAttackGoal(this, 1.0, 60, 10.0F)} for the Witch:
 * 60 tick interval, 10 block movement radius, the 30/30 look target and the
 * {@code performRangedAttack} call. Before a throw it applies the plan's
 * no-waste checks (not drinking, target visible, healing targets still need
 * healing); an aborted throw does not start a new 60 tick cooldown. Potion
 * selection, projectile physics and the target-clearing side effect remain in
 * vanilla {@code Witch.performRangedAttack}.
 */
public final class WitchThrowDriver implements MechanicsDriver {
    private static final double SPEED_MODIFIER = 1.0D;
    private static final int ATTACK_INTERVAL = 60;
    private static final double ATTACK_RADIUS_SQ = 10.0D * 10.0D;

    private final Witch mob;
    private int attackTime = -1;
    private int seeTime;
    private @Nullable UUID lastTargetId;

    public WitchThrowDriver(Witch mob) {
        this.mob = mob;
    }

    @Override
    public void start() {
        this.seeTime = 0;
        this.attackTime = ATTACK_INTERVAL;
        this.lastTargetId = this.mob.getTarget() != null ? this.mob.getTarget().getUUID() : null;
    }

    @Override
    public void stop() {
        this.seeTime = 0;
        this.attackTime = -1;
        this.lastTargetId = null;
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || target.level() != this.mob.level()) {
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.lastTargetId = targetId;
            this.seeTime = 0;
            this.attackTime = ATTACK_INTERVAL;
            if (!this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        }

        double distanceSq = this.mob.distanceToSqr(target.getX(), target.getY(), target.getZ());
        boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
        if (hasLineOfSight) {
            this.seeTime++;
        } else {
            this.seeTime = 0;
        }

        boolean inRange = distanceSq <= ATTACK_RADIUS_SQ && this.seeTime >= 5;
        Vec3 anchor = inRange
                ? RaidSquadService.supportAnchor(this.mob, target, 10.0D)
                : null;
        if (inRange && anchor == null) {
            this.mob.getNavigation().stop();
        } else if (inRange) {
            SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                    this.mob,
                    anchor.x,
                    anchor.y,
                    anchor.z,
                    SPEED_MODIFIER,
                    anchor);
            if (outcome == SafeMovement.PointOutcome.UNREACHABLE
                    || outcome == SafeMovement.PointOutcome.UNSAFE) {
                this.mob.getNavigation().stop();
            }
        } else {
            SafeMovement.moveToTarget(
                    this.mob,
                    target,
                    SPEED_MODIFIER,
                    SafeMovement.TargetPolicy.ranged(10.0D));
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (--this.attackTime != 0) {
            return;
        }

        if (!hasLineOfSight || !this.canThrowAt(target)) {
            // Retry on the next tick instead of entering a fresh 60 tick cooldown.
            this.attackTime = 1;
            return;
        }

        float distanceFactor = (float)Math.sqrt(distanceSq) / 10.0F;
        this.mob.performRangedAttack(target, Mth.clamp(distanceFactor, 0.1F, 1.0F));
        this.attackTime = ATTACK_INTERVAL;
    }

    private boolean canThrowAt(LivingEntity target) {
        if (this.mob.isDrinkingPotion()) {
            return false;
        }

        if (target instanceof Raider raider) {
            return WitchHealTargetGoal.needsHealing(raider);
        }

        return target instanceof Player;
    }
}
