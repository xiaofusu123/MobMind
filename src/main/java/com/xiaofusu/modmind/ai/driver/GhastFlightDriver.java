package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Ghast;

/**
 * Ghast combat flight. It only requests a wanted position through the vanilla
 * GhastMoveControl; travelFlying, collision checks, random floating when idle,
 * and GhastShootFireballGoal are untouched.
 */
public final class GhastFlightDriver implements MechanicsDriver {
    private static final double FIREBALL_RANGE_SQ = 4096.0D;
    private static final double HOVER_HEIGHT_OFFSET = 2.0D;
    private static final double MAX_HEIGHT_DIFFERENCE = 4.0D;

    private final Ghast ghast;

    public GhastFlightDriver(Ghast ghast) {
        this.ghast = ghast;
    }

    @Override
    public void stop() {
        if (!this.ghast.isPassenger()) {
            this.ghast.getMoveControl().setWait();
        }
    }

    @Override
    public void tick() {
        LivingEntity target = this.ghast.getTarget();
        if (target == null) {
            this.ghast.getMoveControl().setWait();
            return;
        }

        double distanceSq = this.ghast.distanceToSqr(target);
        boolean hasLineOfSight = this.ghast.getSensing().hasLineOfSight(target);
        boolean tooFar = distanceSq > FIREBALL_RANGE_SQ;
        boolean heightMismatch = Math.abs(target.getY() - this.ghast.getY()) > MAX_HEIGHT_DIFFERENCE;

        if (tooFar || !hasLineOfSight || heightMismatch) {
            this.ghast.getMoveControl().setWantedPosition(
                    target.getX(),
                    target.getY() + HOVER_HEIGHT_OFFSET,
                    target.getZ(),
                    1.0D);
        } else {
            // Stop asking the GhastMoveControl to keep accelerating toward the
            // old point. Vanilla momentum and collision still apply.
            this.ghast.getMoveControl().setWait();
        }
    }
}
