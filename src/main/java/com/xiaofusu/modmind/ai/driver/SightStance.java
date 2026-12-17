package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.path.PathService;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Bounded line-of-sight stance for the Skeleton bow profile. When sight is
 * blocked for at least 20 ticks, one standable candidate that can see the
 * target is chosen, its path is validated by PathService and followed through
 * vanilla PathNavigation. The stance ends on restored sight, arrival, target
 * change/loss, path failure or Brain release. It never repeatedly backs away.
 */
final class SightStance {
    private static final int BLOCKED_SIGHT_THRESHOLD = 20;
    private static final int SEARCH_RADIUS = 8;
    private static final int SEARCH_VERTICAL_RANGE = 4;
    private static final double MOVE_SPEED = 1.0D;

    private final AbstractSkeleton mob;
    private boolean active;
    private @Nullable UUID targetId;

    SightStance(AbstractSkeleton mob) {
        this.mob = mob;
    }

    void cancel() {
        this.active = false;
        this.targetId = null;
    }

    /**
     * @return true while the stance owns navigation this tick
     */
    boolean tick(LivingEntity target, boolean hasLineOfSight, int seeTime) {
        UUID currentTargetId = target.getUUID();
        if (this.active) {
            if (!currentTargetId.equals(this.targetId)
                    || !target.isAlive()
                    || target.level() != this.mob.level()) {
                this.cancel();
                return false;
            }

            if (hasLineOfSight) {
                this.cancel();
                return false;
            }

            if (this.mob.getNavigation().isDone()) {
                // Arrived without restoring sight: back off before trying again.
                PathService.noteFailure(this.mob, this.targetId);
                this.cancel();
                return false;
            }

            return true;
        }

        if (hasLineOfSight
                || seeTime > -BLOCKED_SIGHT_THRESHOLD
                || !PathService.ready(this.mob, currentTargetId)) {
            return false;
        }

        Vec3 candidate = LandRandomPos.getPos(
                this.mob,
                SEARCH_RADIUS,
                SEARCH_VERTICAL_RANGE,
                blockPos -> this.scoreCandidate(blockPos, target));
        if (candidate == null) {
            PathService.noteFailure(this.mob, currentTargetId);
            return false;
        }

        PathService.Result result = PathService.requestNative(
                this.mob,
                candidate.x,
                candidate.y,
                candidate.z,
                0,
                currentTargetId);
        if (!result.success()) {
            return false;
        }

        this.active = true;
        this.targetId = currentTargetId;
        this.mob.getNavigation().moveTo(result.path(), MOVE_SPEED);
        return true;
    }

    private double scoreCandidate(BlockPos pos, LivingEntity target) {
        if (!this.canSeeFrom(pos, target)) {
            return Double.NEGATIVE_INFINITY;
        }

        return -this.mob.distanceToSqr(
                pos.getX() + 0.5D,
                pos.getY(),
                pos.getZ() + 0.5D);
    }

    private boolean canSeeFrom(BlockPos pos, LivingEntity target) {
        Vec3 eye = new Vec3(
                pos.getX() + 0.5D,
                pos.getY() + this.mob.getEyeHeight(),
                pos.getZ() + 0.5D);
        BlockHitResult hit = this.mob.level().clip(new ClipContext(
                eye,
                target.getEyePosition(),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this.mob));
        return hit.getType() == HitResult.Type.MISS;
    }
}
