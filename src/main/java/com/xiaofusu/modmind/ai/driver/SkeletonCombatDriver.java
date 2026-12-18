package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.SafeMovement;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates AbstractSkeleton's AvoidEntityGoal(Wolf) (priority 3) with the
 * Brain-owned bow or melee attack (priority 4). Both goals carry MOVE in
 * vanilla, so avoidance preempts the attack and suspends it until the avoid
 * path finishes. The wolf trigger range, random away point and 1.0/1.2 speeds
 * are copied from the vanilla goal.
 */
public final class SkeletonCombatDriver implements MechanicsDriver {
    private static final float AVOID_RANGE = 6.0F;
    private static final double WALK_SPEED = 1.0D;
    private static final double SPRINT_SPEED = 1.2D;

    private final AbstractSkeleton mob;
    private final MechanicsDriver attack;
    private final TargetingConditions avoidConditions;
    private @Nullable Wolf toAvoid;
    private @Nullable Path avoidPath;
    private boolean attackRunning;

    public SkeletonCombatDriver(AbstractSkeleton mob, MechanicsDriver attack) {
        this.mob = mob;
        this.attack = attack;
        this.avoidConditions = TargetingConditions.forCombat()
                .range(AVOID_RANGE)
                .selector((entity, level) -> EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(entity));
    }

    @Override
    public void start() {
        this.toAvoid = null;
        this.avoidPath = null;
        this.attack.start();
        this.attackRunning = true;
    }

    @Override
    public void stop() {
        this.toAvoid = null;
        this.avoidPath = null;
        if (this.attackRunning) {
            this.attack.stop();
            this.attackRunning = false;
        }
    }

    @Override
    public void tick() {
        boolean fullTick = AiTickClock.isFullAiTick(this.mob);
        if (this.toAvoid != null) {
            if (!fullTick) {
                return;
            }

            if (!this.mob.getNavigation().isDone()) {
                if (this.mob.distanceToSqr(this.toAvoid) < 49.0D) {
                    this.mob.getNavigation().setSpeedModifier(SPRINT_SPEED);
                } else {
                    this.mob.getNavigation().setSpeedModifier(WALK_SPEED);
                }

                return;
            }

            // Vanilla stops AvoidEntityGoal during cleanup, then the update
            // pass may start it again (priority 3) before the attack goal.
            this.toAvoid = null;
        }

        if (fullTick && this.tryStartAvoidance()) {
            if (this.attackRunning) {
                this.attack.stop();
                this.attackRunning = false;
            }

            this.mob.getNavigation().moveTo(this.avoidPath, WALK_SPEED);
            this.avoidPath = null;
            return;
        }

        if (!this.attackRunning) {
            this.attack.start();
            this.attackRunning = true;
        }

        this.attack.tick();
    }

    /**
     * Mirrors AvoidEntityGoal.canUse for the vanilla Wolf avoidance goal.
     */
    private boolean tryStartAvoidance() {
        if (!(this.mob.level() instanceof ServerLevel serverLevel)) {
            return false;
        }

        List<Wolf> wolves = serverLevel.getEntitiesOfClass(
                Wolf.class,
                this.mob.getBoundingBox().inflate(AVOID_RANGE, 3.0D, AVOID_RANGE),
                wolf -> true);
        Wolf nearest = serverLevel.getNearestEntity(
                wolves,
                this.avoidConditions,
                this.mob,
                this.mob.getX(),
                this.mob.getY(),
                this.mob.getZ());
        if (nearest == null) {
            return false;
        }

        Vec3 candidate = DefaultRandomPos.getPosAway(this.mob, 16, 7, nearest.position());
        if (candidate == null) {
            return false;
        }

        if (nearest.distanceToSqr(candidate.x, candidate.y, candidate.z) < nearest.distanceToSqr(this.mob)) {
            return false;
        }

        SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                this.mob,
                candidate.x,
                candidate.y,
                candidate.z,
                WALK_SPEED,
                nearest.getUUID());
        if (outcome != SafeMovement.PointOutcome.MOVED) {
            return false;
        }

        Path path = this.mob.getNavigation().getPath();
        if (path == null) {
            return false;
        }

        this.toAvoid = nearest;
        this.avoidPath = path;
        return true;
    }
}
