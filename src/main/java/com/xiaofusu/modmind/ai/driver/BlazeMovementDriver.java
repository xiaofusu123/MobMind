package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Blaze;

/**
 * Reproduces BlazeAttackGoal's vanilla wanted-position and look requests. It
 * only reads the attack driver's lastSeen state; attack timing remains in the
 * attack driver.
 */
public final class BlazeMovementDriver implements MechanicsDriver {
    private final Blaze blaze;
    private final BlazeAttackDriver attack;

    public BlazeMovementDriver(Blaze blaze, BlazeAttackDriver attack) {
        this.blaze = blaze;
        this.attack = attack;
    }

    @Override
    public void stop() {
        if (!this.blaze.isPassenger()) {
            this.blaze.getMoveControl().setWait();
        }
    }

    @Override
    public void tick() {
        LivingEntity target = this.blaze.getTarget();
        if (target == null) {
            return;
        }

        boolean hasLineOfSight = this.blaze.getSensing().hasLineOfSight(target);
        double distanceSq = this.blaze.distanceToSqr(target);
        double followDistance = this.blaze.getAttributeValue(Attributes.FOLLOW_RANGE);

        if (distanceSq < 4.0D) {
            if (hasLineOfSight) {
                this.blaze.getMoveControl().setWantedPosition(
                        target.getX(),
                        target.getY(),
                        target.getZ(),
                        1.0D);
            }
        } else if (distanceSq < followDistance * followDistance && hasLineOfSight) {
            this.blaze.getLookControl().setLookAt(target, 10.0F, 10.0F);
        } else if (this.attack.lastSeen() < 5) {
            this.blaze.getMoveControl().setWantedPosition(
                    target.getX(),
                    target.getY(),
                    target.getZ(),
                    1.0D);
        }
    }
}
