package com.xiaofusu.modmind.ai.driver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Creeper;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of vanilla {@code SwellGoal}. It only writes the creeper's
 * swell direction (the synced {@code DATA_SWELL_DIR}); the countdown,
 * priming sound/game event and explosion stay in {@code Creeper.tick}.
 * While this driver is active it owns the MOVE intent, so the Brain must not
 * submit horizontal approach movement.
 */
public final class CreeperSwellDriver {
    private final Creeper creeper;
    private @Nullable LivingEntity target;
    private boolean active;

    public CreeperSwellDriver(Creeper creeper) {
        this.creeper = creeper;
    }

    public boolean isActive() {
        return this.active;
    }

    public void reset() {
        this.active = false;
        this.target = null;
    }

    /**
     * @return true while the swell rule owns movement (vanilla SwellGoal has the
     * MOVE flag and outranks the creeper's melee goal)
     */
    public boolean tick() {
        boolean fullTick = AiTickClock.isFullAiTick(this.creeper);
        if (this.active) {
            if (fullTick && !this.canUse()) {
                this.active = false;
                this.target = null;
                return false;
            }

            this.tickState();
            return true;
        }

        if (!fullTick || !this.canUse()) {
            return false;
        }

        this.active = true;
        this.creeper.getNavigation().stop();
        this.target = this.creeper.getTarget();
        this.tickState();
        return true;
    }

    private boolean canUse() {
        LivingEntity currentTarget = this.creeper.getTarget();
        return this.creeper.getSwellDir() > 0
                || currentTarget != null && this.creeper.distanceToSqr(currentTarget) < 9.0D;
    }

    private void tickState() {
        if (this.target == null) {
            this.creeper.setSwellDir(-1);
        } else if (this.creeper.distanceToSqr(this.target) > 49.0D) {
            this.creeper.setSwellDir(-1);
        } else if (!this.creeper.getSensing().hasLineOfSight(this.target)) {
            this.creeper.setSwellDir(-1);
        } else {
            this.creeper.setSwellDir(1);
        }
    }
}
