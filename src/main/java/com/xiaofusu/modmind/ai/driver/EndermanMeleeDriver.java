package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.EnderMan;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of MeleeAttackGoal(this, 1.0, false) for an Enderman whose MOVE and
 * LOOK Goals are owned by the Brain. Path following stays in vanilla
 * PathNavigation; only the goal's own movement request is reproduced here.
 */
public final class EndermanMeleeDriver implements MechanicsDriver {
    private static final double SPEED_MODIFIER = 1.0D;
    private static final int ATTACK_INTERVAL = 20;

    private final EnderMan enderman;
    private int ticksUntilNextPathRecalculation;
    private int ticksUntilNextAttack = ATTACK_INTERVAL;
    private double pathedTargetX;
    private double pathedTargetY;
    private double pathedTargetZ;
    private @Nullable UUID lastTargetId;

    public EndermanMeleeDriver(EnderMan enderman) {
        this.enderman = enderman;
    }

    @Override
    public void start() {
        // The old MeleeAttackGoal's private cooldown is gone. Start from a full
        // vanilla interval so takeover can never attack sooner.
        this.ticksUntilNextAttack = ATTACK_INTERVAL;
        this.ticksUntilNextPathRecalculation = 0;
        this.pathedTargetX = 0.0D;
        this.pathedTargetY = 0.0D;
        this.pathedTargetZ = 0.0D;
        this.lastTargetId = null;
    }

    @Override
    public void stop() {
        if (!this.enderman.isPassenger()) {
            this.enderman.getNavigation().stop();
        }
    }

    @Override
    public void tick() {
        LivingEntity target = this.enderman.getTarget();
        if (target == null || !target.isAlive()) {
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.lastTargetId = targetId;
            this.ticksUntilNextPathRecalculation = 0;
            this.ticksUntilNextAttack = Math.max(this.ticksUntilNextAttack, ATTACK_INTERVAL);
        }

        this.enderman.getLookControl().setLookAt(target, 30.0F, 30.0F);
        this.ticksUntilNextPathRecalculation = Math.max(this.ticksUntilNextPathRecalculation - 1, 0);

        boolean hasLineOfSight = this.enderman.getSensing().hasLineOfSight(target);
        boolean targetMoved = this.pathedTargetX == 0.0D
                && this.pathedTargetY == 0.0D
                && this.pathedTargetZ == 0.0D
                || target.distanceToSqr(this.pathedTargetX, this.pathedTargetY, this.pathedTargetZ) >= 1.0D
                || this.enderman.getRandom().nextFloat() < 0.05F;

        if (hasLineOfSight && this.ticksUntilNextPathRecalculation <= 0 && targetMoved) {
            this.pathedTargetX = target.getX();
            this.pathedTargetY = target.getY();
            this.pathedTargetZ = target.getZ();
            this.ticksUntilNextPathRecalculation = 4 + this.enderman.getRandom().nextInt(7);

            double distanceSq = this.enderman.distanceToSqr(target);
            if (distanceSq > 1024.0D) {
                this.ticksUntilNextPathRecalculation += 10;
            } else if (distanceSq > 256.0D) {
                this.ticksUntilNextPathRecalculation += 5;
            }

            if (!this.enderman.getNavigation().moveTo(target, SPEED_MODIFIER)) {
                this.ticksUntilNextPathRecalculation += 15;
            }
        }

        this.ticksUntilNextAttack = Math.max(this.ticksUntilNextAttack - 1, 0);
        if (this.ticksUntilNextAttack <= 0
                && this.enderman.isWithinMeleeAttackRange(target)
                && this.enderman.getSensing().hasLineOfSight(target)) {
            this.ticksUntilNextAttack = ATTACK_INTERVAL;
            this.enderman.swing(InteractionHand.MAIN_HAND);
            if (this.enderman.level() instanceof ServerLevel serverLevel) {
                this.enderman.doHurtTarget(serverLevel, target);
            }
        }
    }
}
