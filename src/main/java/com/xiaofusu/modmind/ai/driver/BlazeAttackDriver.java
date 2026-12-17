package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.Vec3;

/**
 * Exact attack-state equivalent of Blaze.BlazeAttackGoal. Movement and look
 * control are intentionally not written here; BlazeMovementDriver owns those
 * Brain requests.
 */
public final class BlazeAttackDriver implements MechanicsDriver {
    private final Blaze blaze;
    private int attackStep;
    private int attackTime;
    private int lastSeen;

    public BlazeAttackDriver(Blaze blaze) {
        this.blaze = blaze;
    }

    @Override
    public void start() {
        this.attackStep = 0;
        this.attackTime = 0;
        this.lastSeen = 0;
        this.blaze.setCharged(false);
    }

    @Override
    public void stop() {
        this.blaze.setCharged(false);
        this.lastSeen = 0;
    }

    @Override
    public void tick() {
        this.attackTime--;
        LivingEntity target = this.blaze.getTarget();
        if (target == null) {
            return;
        }

        boolean hasLineOfSight = this.blaze.getSensing().hasLineOfSight(target);
        if (hasLineOfSight) {
            this.lastSeen = 0;
        } else {
            this.lastSeen++;
        }

        double distanceSq = this.blaze.distanceToSqr(target);
        if (distanceSq < 4.0D) {
            if (!hasLineOfSight) {
                return;
            }

            if (this.attackTime <= 0) {
                this.attackTime = 20;
                if (this.blaze.level() instanceof ServerLevel serverLevel) {
                    this.blaze.doHurtTarget(serverLevel, target);
                }
            }
        } else if (distanceSq < this.followDistance() * this.followDistance() && hasLineOfSight) {
            this.tickRangedAttack(target, distanceSq);
        }
    }

    private void tickRangedAttack(LivingEntity target, double distanceSq) {
        if (this.attackTime > 0) {
            return;
        }

        double offsetX = target.getX() - this.blaze.getX();
        double offsetY = target.getY(0.5D) - this.blaze.getY(0.5D);
        double offsetZ = target.getZ() - this.blaze.getZ();
        this.attackStep++;

        if (this.attackStep == 1) {
            this.attackTime = 60;
            this.blaze.setCharged(true);
        } else if (this.attackStep <= 4) {
            this.attackTime = 6;
        } else {
            this.attackTime = 100;
            this.attackStep = 0;
            this.blaze.setCharged(false);
        }

        if (this.attackStep > 1) {
            double velocity = Math.sqrt(Math.sqrt(distanceSq)) * 0.5D;
            if (!this.blaze.isSilent()) {
                this.blaze.level().levelEvent(null, 1018, this.blaze.blockPosition(), 0);
            }

            Vec3 direction = new Vec3(
                    this.blaze.getRandom().triangle(offsetX, 2.297D * velocity),
                    offsetY,
                    this.blaze.getRandom().triangle(offsetZ, 2.297D * velocity));
            SmallFireball fireball = new SmallFireball(this.blaze.level(), this.blaze, direction.normalize());
            fireball.setPos(fireball.getX(), this.blaze.getY(0.5D) + 0.5D, fireball.getZ());
            this.blaze.level().addFreshEntity(fireball);
        }
    }

    private double followDistance() {
        return this.blaze.getAttributeValue(Attributes.FOLLOW_RANGE);
    }

    int lastSeen() {
        return this.lastSeen;
    }
}
