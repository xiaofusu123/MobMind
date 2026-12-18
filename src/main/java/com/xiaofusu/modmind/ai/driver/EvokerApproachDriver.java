package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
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
        boolean inRange = distanceSq <= STANDOFF_DISTANCE_SQ && hasLineOfSight;
        Vec3 anchor = inRange
                ? RaidSquadService.supportAnchor(this.mob, target, 12.0D)
                : null;
        boolean playerNearby = RaidSquadService.hasPlayerWithin(this.mob, 9.0D);
        if (playerNearby) {
            this.ticksUntilNextPath = 0;
            if (!this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        } else if (anchor != null) {
            this.ticksUntilNextPath--;
            if (this.ticksUntilNextPath <= 0) {
                SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                        this.mob,
                        anchor.x,
                        anchor.y,
                        anchor.z,
                        SPEED_MODIFIER,
                        anchor);
                this.ticksUntilNextPath = outcome == SafeMovement.PointOutcome.UNREACHABLE
                        || outcome == SafeMovement.PointOutcome.UNSAFE
                        ? PATH_RETRY_TICKS * 2
                        : PATH_RETRY_TICKS;
            }
        } else if (!inRange) {
            if (target instanceof Player && distanceSq <= 81.0D) {
                this.ticksUntilNextPath = 0;
                if (!this.mob.isPassenger()) {
                    this.mob.getNavigation().stop();
                }
                this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
                return;
            }
            this.ticksUntilNextPath--;
            if (this.ticksUntilNextPath <= 0) {
                SafeMovement.TargetOutcome outcome = SafeMovement.moveToTarget(
                        this.mob,
                        target,
                        SPEED_MODIFIER,
                        SafeMovement.TargetPolicy.ranged(12.0D));
                this.ticksUntilNextPath = outcome == SafeMovement.TargetOutcome.NO_PATH
                        ? PATH_RETRY_TICKS * 2
                        : PATH_RETRY_TICKS;
            }
        } else {
            this.ticksUntilNextPath = 0;
            this.mob.getNavigation().stop();
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
    }
}
