package com.xiaofusu.modmind.ai.driver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.phys.Vec3;

/**
 * Equivalent of vanilla {@code LeapAtTargetGoal(spider, 0.4F)}. The impulse is
 * submitted on the same full AI tick and with the same 2-4 block, on-ground
 * and random conditions as the vanilla goal. It never creates a path and is
 * never re-applied while the spider is still airborne.
 */
public final class SpiderLeapDriver {
    private static final float LEAP_VERTICAL_SPEED = 0.4F;
    private static final double MIN_DISTANCE_SQ = 4.0D;
    private static final double MAX_DISTANCE_SQ = 16.0D;

    private final Spider spider;
    private boolean active;

    public SpiderLeapDriver(Spider spider) {
        this.spider = spider;
    }

    public boolean isActive() {
        return this.active;
    }

    public void cancel() {
        this.active = false;
    }

    /**
     * @return true while a leap is airborne and owns the MOVE/JUMP intent
     */
    public boolean tick() {
        if (!AiTickClock.isFullAiTick(this.spider)) {
            return this.active;
        }

        if (this.active && this.spider.onGround()) {
            // LeapAtTargetGoal.canContinueToUse() is !mob.onGround().
            this.active = false;
        }

        if (!this.active && this.canUse()) {
            this.start();
            this.active = true;
        }

        return this.active;
    }

    private boolean canUse() {
        if (this.spider.hasControllingPassenger()) {
            return false;
        }

        LivingEntity target = this.spider.getTarget();
        if (target == null) {
            return false;
        }

        double distanceSq = this.spider.distanceToSqr(target);
        if (distanceSq < MIN_DISTANCE_SQ || distanceSq > MAX_DISTANCE_SQ) {
            return false;
        }

        return this.spider.onGround()
                && this.spider.getRandom().nextInt(reducedTickDelay(5)) == 0;
    }

    private void start() {
        LivingEntity target = this.spider.getTarget();
        if (target == null) {
            return;
        }

        Vec3 velocity = this.spider.getDeltaMovement();
        Vec3 direction = new Vec3(
                target.getX() - this.spider.getX(),
                0.0D,
                target.getZ() - this.spider.getZ());
        if (direction.lengthSqr() > 1.0E-7D) {
            direction = direction.normalize().scale(0.4D).add(velocity.scale(0.2D));
        }

        this.spider.setDeltaMovement(direction.x, LEAP_VERTICAL_SPEED, direction.z);
    }

    private static int reducedTickDelay(int reduction) {
        // Goal.reducedTickDelay is protected; keep the exact vanilla formula.
        return (reduction + 1) / 2;
    }
}
