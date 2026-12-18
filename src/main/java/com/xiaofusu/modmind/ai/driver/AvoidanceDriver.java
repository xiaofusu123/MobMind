package com.xiaofusu.modmind.ai.driver;

import java.util.List;
import java.util.function.Predicate;

import com.xiaofusu.modmind.ai.path.SafeMovement;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of the parts of vanilla {@code AvoidEntityGoal} used by the
 * illagers. It owns navigation only while an away-path is running and starts
 * avoidance only on a full AI tick, matching the vanilla goal selector.
 */
public final class AvoidanceDriver {
    public record AvoidTarget(
            Class<? extends LivingEntity> type,
            float range,
            double walkSpeed,
            double sprintSpeed,
            TargetingConditions conditions) {
        public static AvoidTarget of(
                Class<? extends LivingEntity> type,
                float range,
                double walkSpeed,
                double sprintSpeed) {
            return of(type, range, walkSpeed, sprintSpeed, entity -> true);
        }

        public static AvoidTarget of(
                Class<? extends LivingEntity> type,
                float range,
                double walkSpeed,
                double sprintSpeed,
                Predicate<? super LivingEntity> predicateOnAvoidEntity) {
            TargetingConditions conditions = TargetingConditions.forCombat()
                    .range(range)
                    .selector((entity, level) -> EntitySelector.NO_CREATIVE_OR_SPECTATOR.test(entity)
                            && predicateOnAvoidEntity.test(entity));
            return new AvoidTarget(type, range, walkSpeed, sprintSpeed, conditions);
        }
    }

    private final PathfinderMob mob;
    private final List<AvoidTarget> targets;
    private @Nullable LivingEntity toAvoid;
    private @Nullable Path path;
    private boolean active;

    public AvoidanceDriver(PathfinderMob mob, List<AvoidTarget> targets) {
        this.mob = mob;
        this.targets = List.copyOf(targets);
    }

    public boolean isActive() {
        return this.active;
    }

    /**
     * @return true when avoidance currently owns navigation; the combat driver
     * must not submit its own attack movement in that case
     */
    public boolean tick() {
        boolean fullTick = AiTickClock.isFullAiTick(this.mob);
        if (this.active) {
            if (!fullTick) {
                return true;
            }

            if (!this.mob.getNavigation().isDone()) {
                this.mob.getNavigation().setSpeedModifier(
                        this.mob.distanceToSqr(this.toAvoid) < 49.0D
                                ? this.currentTarget().sprintSpeed()
                                : this.currentTarget().walkSpeed());
                return true;
            }

            this.clearState();
        }

        if (!fullTick) {
            return false;
        }

        return this.tryStart();
    }

    /**
     * Drop the away path without changing navigation. Used when a
     * higher-priority state (for example spell casting) takes over.
     */
    public void cancel() {
        this.clearState();
    }

    /**
     * Re-submit the active away path after a lower-priority driver's stop()
     * cleared navigation in the same tick.
     */
    public void reissueNavigation() {
        if (this.active && this.path != null && this.toAvoid != null
                && !this.mob.getNavigation().isDone()) {
            this.mob.getNavigation().moveTo(this.path, this.currentTarget().walkSpeed());
        }
    }

    private boolean tryStart() {
        if (!(this.mob.level() instanceof ServerLevel serverLevel)) {
            return false;
        }

        for (AvoidTarget avoidTarget : this.targets) {
            List<? extends LivingEntity> nearby = this.mob.level().getEntitiesOfClass(
                    avoidTarget.type(),
                    this.mob.getBoundingBox().inflate(avoidTarget.range(), 3.0D, avoidTarget.range()),
                    entity -> true);
            LivingEntity nearest = serverLevel.getNearestEntity(
                    nearby,
                    avoidTarget.conditions(),
                    this.mob,
                    this.mob.getX(),
                    this.mob.getY(),
                    this.mob.getZ());
            if (nearest == null) {
                continue;
            }

            Vec3 candidate = DefaultRandomPos.getPosAway(this.mob, 16, 7, nearest.position());
            if (candidate == null
                    || nearest.distanceToSqr(candidate.x, candidate.y, candidate.z)
                            < nearest.distanceToSqr(this.mob)) {
                continue;
            }

            SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                    this.mob,
                    candidate.x,
                    candidate.y,
                    candidate.z,
                    avoidTarget.walkSpeed(),
                    nearest.getUUID());
            if (outcome == SafeMovement.PointOutcome.KEEP_CURRENT) {
                return false;
            }

            Path avoidPath = this.mob.getNavigation().getPath();
            if (outcome != SafeMovement.PointOutcome.MOVED || avoidPath == null) {
                continue;
            }

            this.toAvoid = nearest;
            this.path = avoidPath;
            this.active = true;
            this.mob.getNavigation().moveTo(avoidPath, avoidTarget.walkSpeed());
            return true;
        }

        return false;
    }

    private AvoidTarget currentTarget() {
        // The active target always came from this list; guard against a
        // concurrent list change just in case.
        for (AvoidTarget target : this.targets) {
            if (target.type().isInstance(this.toAvoid)) {
                return target;
            }
        }

        return this.targets.get(0);
    }

    private void clearState() {
        this.active = false;
        this.toAvoid = null;
        this.path = null;
    }
}
