package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.monster.Guardian;

/**
 * Equivalent of {@code Guardian.GuardianAttackGoal}. It keeps the vanilla
 * attack state machine exactly: -10 warm-up, activation on attackTime 0 with
 * synced active target and entity event 21, 80/60 tick beam duration, vanilla
 * indirect-magic damage plus {@code doHurtTarget}, line-of-sight target clear,
 * and the stop cleanup (clear active target/target, trigger random stroll).
 * Water navigation and GuardianMoveControl remain untouched.
 */
public final class GuardianBeamDriver implements MechanicsDriver {
    private final Guardian guardian;
    private final boolean elder;
    private int attackTime;
    private boolean running;

    public GuardianBeamDriver(Guardian guardian) {
        this.guardian = guardian;
        this.elder = guardian instanceof ElderGuardian;
    }

    @Override
    public void start() {
        this.attackTime = -10;
        this.running = true;
        this.guardian.getNavigation().stop();
        LivingEntity target = this.guardian.getTarget();
        if (target != null) {
            this.guardian.getLookControl().setLookAt(target, 90.0F, 90.0F);
        }

        this.guardian.needsSync = true;
    }

    @Override
    public void stop() {
        if (this.running) {
            this.stopGoal();
            this.running = false;
        }
    }

    @Override
    public void tick() {
        if (!this.running) {
            return;
        }

        if (AiTickClock.isFullAiTick(this.guardian) && !this.canContinueToUse()) {
            this.stopGoal();
            this.running = false;
            return;
        }

        LivingEntity target = this.guardian.getTarget();
        if (target == null) {
            return;
        }

        this.guardian.getNavigation().stop();
        this.guardian.getLookControl().setLookAt(target, 90.0F, 90.0F);
        if (!this.guardian.hasLineOfSight(target)) {
            this.guardian.setTarget(null);
            return;
        }

        this.attackTime++;
        if (this.attackTime == 0) {
            this.guardian.setActiveAttackTarget(target.getId());
            if (!this.guardian.isSilent()) {
                this.guardian.level().broadcastEntityEvent(this.guardian, (byte)21);
            }
        } else if (this.attackTime >= this.guardian.getAttackDuration()) {
            float damage = 1.0F;
            if (this.guardian.level().getDifficulty() == Difficulty.HARD) {
                damage += 2.0F;
            }

            if (this.elder) {
                damage += 2.0F;
            }

            ServerLevel serverLevel = (ServerLevel)this.guardian.level();
            target.hurtServer(
                    serverLevel,
                    this.guardian.damageSources().indirectMagic(this.guardian, this.guardian),
                    damage);
            this.guardian.doHurtTarget(serverLevel, target);
            this.guardian.setTarget(null);
        }
    }

    private boolean canContinueToUse() {
        LivingEntity target = this.guardian.getTarget();
        return target != null && target.isAlive()
                && (this.elder || this.guardian.distanceToSqr(target) > 9.0D);
    }

    private void stopGoal() {
        this.guardian.setActiveAttackTarget(0);
        this.guardian.setTarget(null);
        if (this.guardian.randomStrollGoal != null) {
            this.guardian.randomStrollGoal.trigger();
        }
    }

}
