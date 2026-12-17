package com.xiaofusu.modmind.ai;

import java.util.List;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jspecify.annotations.Nullable;

/**
 * Static definition of one GoalSelector profile. State is kept in the
 * per-entity {@link BrainAgent} and its {@link MechanicsDriver}s.
 */
public interface MobProfile {
    /**
     * Profile-specific activation checks. The common checks (alive, target,
     * riding, leashing, detail radius, and so on) have already passed.
     */
    boolean canActivate(Mob mob);

    /**
     * Profile-specific release checks. The common checks have already passed.
     */
    default boolean shouldRelease(Mob mob) {
        return false;
    }

    /**
     * Create fresh per-entity drivers. Drivers must not retain state between
     * activations.
     */
    List<MechanicsDriver> createDrivers(Mob mob);

    /**
     * Create post-MoveControl movement overlays (for example Zombie Boids or
     * the zombie leader anchor). Overlays must also check the detail layer and
     * their own configuration on every application.
     */
    default List<MovementOverlay> createOverlays(Mob mob) {
        return List.of();
    }

    /**
     * Restoring a target that an old Goal cleared is only allowed when the
     * snapshot is still a legal target for this profile.
     */
    default boolean isTargetValid(Mob mob, LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && target.level() == mob.level();
    }

    /**
     * Capture profile-specific vanilla state that a target restore must not
     * reset (for example EnderMan.targetChangeTime).
     */
    default @Nullable Object captureTargetRestoreState(Mob mob) {
        return null;
    }

    /**
     * Restore an old target after the old Goal's stop() cleared it. The
     * default uses the vanilla setter; profiles may re-apply extra state.
     */
    default void restoreTarget(Mob mob, LivingEntity target, @Nullable Object restoreState) {
        mob.setTarget(target);
    }
}
