package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.illager.Evoker;
import org.jspecify.annotations.Nullable;

/**
 * Bounded approach/stand-off for the evoker. Vanilla has no chase goal; this
 * only uses the vanilla ground navigation to reach a position within spell
 * range with a line of sight, then stops. It does not change spell timing or
 * effect and never runs while casting or avoiding.
 */
public final class EvokerApproachDriver implements MechanicsDriver {
    private static final double SPEED_MODIFIER = 1.0D;
    private static final double STANDOFF_DISTANCE_SQ = 12.0D * 12.0D;
    private static final int PATH_RETRY_TICKS = 10;

    private final Evoker mob;
    private int ticksUntilNextPath;
    private @Nullable UUID lastTargetId;

    public EvokerApproachDriver(Evoker mob) {
        this.mob = mob;
    }

    @Override
    public void start() {
        this.ticksUntilNextPath = 0;
        this.lastTargetId = null;
    }

    @Override
    public void stop() {
        this.cancel();
    }

    public void cancel() {
        this.ticksUntilNextPath = 0;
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
            this.ticksUntilNextPath = 0;
            if (!this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        }

        double distanceSq = this.mob.distanceToSqr(target);
        boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
        if (distanceSq > STANDOFF_DISTANCE_SQ || !hasLineOfSight) {
            this.ticksUntilNextPath--;
            if (this.ticksUntilNextPath <= 0) {
                boolean moved = this.mob.getNavigation().moveTo(target, SPEED_MODIFIER);
                this.ticksUntilNextPath = moved ? PATH_RETRY_TICKS : PATH_RETRY_TICKS * 2;
            }
        } else {
            this.ticksUntilNextPath = 0;
            this.mob.getNavigation().stop();
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
    }
}
