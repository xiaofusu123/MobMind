package com.xiaofusu.modmind.ai;

import com.xiaofusu.modmind.ai.context.ContextService;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Shared safety gates and bounded horizontal push used by Zombie Boids and the
 * zombie leader anchor. It only edits delta movement after MoveControl;
 * collision, fluid, fire and support checks still apply before travel.
 */
public final class MovementOverlaySupport {
    public static final double MAX_SPEED_SQ = 0.0625D;
    private static final double PREDICTION_TICKS = 4.0D;

    private MovementOverlaySupport() {
    }

    /**
     * Safety/attack gates from the architecture: overlays are disabled in
     * liquids, while using an item (attack/charge freeze), while mounted or
     * when the current speed already exceeds the overlay ceiling.
     */
    public static boolean canApply(Mob mob) {
        if (mob.isRemoved()
                || !mob.isAlive()
                || mob.isNoAi()
                || mob.isPassenger()
                || mob.isVehicle()
                || mob.isLeashed()) {
            return false;
        }

        if (mob.isInWater() || mob.isInLava() || mob.isUsingItem()) {
            return false;
        }

        if (mob.getY() <= mob.level().getMinY() + 1.0D) {
            return false;
        }

        Vec3 current = mob.getDeltaMovement();
        return current.x * current.x + current.z * current.z <= MAX_SPEED_SQ;
    }

    /**
     * Adds a bounded horizontal push after checking collision, destination
     * fluid, support below and fire. Returns false when the push was rejected.
     */
    public static boolean applyHorizontalPush(Mob mob, double directionX, double directionZ, double strength) {
        double lengthSq = directionX * directionX + directionZ * directionZ;
        if (lengthSq < 1.0E-8D || strength <= 0.0D) {
            return false;
        }

        double length = Math.sqrt(lengthSq);
        Vec3 current = mob.getDeltaMovement();
        double addX = directionX / length * strength;
        double addZ = directionZ / length * strength;
        double nextX = current.x + addX;
        double nextZ = current.z + addZ;
        if (nextX * nextX + nextZ * nextZ > MAX_SPEED_SQ) {
            return false;
        }

        Vec3 predicted = new Vec3(addX * PREDICTION_TICKS, 0.0D, addZ * PREDICTION_TICKS);
        if (!mob.level().noCollision(mob, mob.getBoundingBox().move(predicted))) {
            return false;
        }

        BlockPos destination = BlockPos.containing(
                mob.getX() + predicted.x,
                mob.getY(),
                mob.getZ() + predicted.z);
        if (!mob.level().getFluidState(destination).isEmpty()) {
            return false;
        }

        BlockPos support = destination.below();
        if (mob.level().getBlockState(support).getCollisionShape(mob.level(), support).isEmpty()) {
            return false;
        }

        if (mob.level().getBlockState(destination).is(BlockTags.FIRE)) {
            return false;
        }

        Vec3 predictedPosition = mob.position().add(predicted);
        if (!ContextService.withinConstraints(mob, predictedPosition)) {
            return false;
        }

        mob.setDeltaMovement(nextX, current.y, nextZ);
        return true;
    }
}
