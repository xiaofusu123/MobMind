package com.xiaofusu.modmind.ai;

import java.util.List;

import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;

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
     * Whether this profile can honor all read-only hard constraints supplied
     * by active event contexts. Goal movement is clamped at pre-travel and
     * post-step hooks, so navigation/velocity profiles can rely on the
     * default. Profiles with unguarded position changes (for example
     * Enderman teleporting) must override this to false.
     */
    default boolean supportsContextConstraints(Mob mob, List<ContextConstraint> constraints) {
        return true;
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
     * Path computation backend used when the global Layered switch is enabled.
     * Native stays the default so profiles opt in only after their ground
     * navigation switches are expressible by the Layered backend.
     */
    default PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.NATIVE;
    }

    /**
     * Raid organisation roles this profile allows. An empty list means the
     * profile never participates in the raid role layer.
     */
    default List<RaidRoleKind> allowedRaidRoles(Mob mob) {
        return List.of();
    }

    /**
     * Deterministic role plan for one member of a raid role group. The
     * returned kind must also be present in {@link #allowedRaidRoles(Mob)}.
     */
    default @Nullable RaidRoleKind chooseRaidRole(Mob mob, int orderIndex, int groupSize) {
        return null;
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
