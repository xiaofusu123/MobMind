package com.xiaofusu.modmind.ai.context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.xiaofusu.modmind.MobMind;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

/**
 * Registry and level lifecycle owner for read-only event context providers.
 *
 * <p>The service is intentionally small: providers keep their own per-level
 * snapshots, while this class orders registration, tick refresh, entity leave
 * cleanup and level unload. It never scans the world or all loaded entities.</p>
 */
public final class ContextService {
    private static final Map<String, ContextProvider> PROVIDERS = new LinkedHashMap<>();

    private ContextService() {
    }

    public static void bootstrap() {
        if (!PROVIDERS.isEmpty()) {
            return;
        }

        register(RaidContextProvider.INSTANCE);
        register(PatrolContextProvider.INSTANCE);
        register(TrialSpawnerContextProvider.INSTANCE);
    }

    public static void register(ContextProvider provider) {
        PROVIDERS.putIfAbsent(provider.eventType(), provider);
    }

    public static void onLevelTick(ServerLevel level) {
        for (ContextProvider provider : PROVIDERS.values()) {
            try {
                provider.onLevelTick(level);
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind event context refresh failed for {}",
                        provider.eventType(),
                        exception);
            }
        }
    }

    public static void onEntityLeave(ServerLevel level, Mob mob) {
        for (ContextProvider provider : PROVIDERS.values()) {
            try {
                provider.onEntityLeave(level, mob);
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind event context leave cleanup failed for {}",
                        provider.eventType(),
                        exception);
            }
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        for (ContextProvider provider : PROVIDERS.values()) {
            try {
                provider.onLevelUnload(level);
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind event context unload cleanup failed for {}",
                        provider.eventType(),
                        exception);
            }
        }
    }

    public static List<EventContext> contextsFor(Mob mob) {
        if (PROVIDERS.isEmpty()) {
            return List.of();
        }

        ArrayList<EventContext> result = null;
        for (ContextProvider provider : PROVIDERS.values()) {
            List<EventContext> contexts = provider.contextsFor(mob);
            if (contexts.isEmpty()) {
                continue;
            }

            if (result == null) {
                result = new ArrayList<>();
            }
            result.addAll(contexts);
        }

        return result == null ? List.of() : List.copyOf(result);
    }

    public static List<ContextConstraint> constraintsFor(Mob mob) {
        if (PROVIDERS.isEmpty()) {
            return List.of();
        }

        ArrayList<ContextConstraint> result = null;
        for (ContextProvider provider : PROVIDERS.values()) {
            List<ContextConstraint> constraints = provider.constraintsFor(mob);
            if (constraints.isEmpty()) {
                continue;
            }

            if (result == null) {
                result = new ArrayList<>();
            }
            result.addAll(constraints);
        }

        return result == null ? List.of() : List.copyOf(result);
    }

    public static boolean deniesBrainActivation(Mob mob) {
        for (ContextProvider provider : PROVIDERS.values()) {
            if (provider.deniesBrainActivation(mob)) {
                return true;
            }
        }

        return false;
    }

    /**
     * True when the entity's current position is inside every active event
     * hard constraint. Activation uses this to avoid taking over a member that
     * is already outside the safe radius.
     */
    public static boolean withinConstraints(Mob mob) {
        return withinConstraints(mob, constraintsFor(mob));
    }

    public static boolean withinConstraints(Mob mob, List<ContextConstraint> constraints) {
        return constraints.isEmpty() || allowsAll(constraints, mob.position());
    }

    /**
     * Position-only constraint query used by movement prediction (Boids,
     * safe edge search) before the entity actually moves.
     */
    public static boolean withinConstraints(Mob mob, Vec3 position) {
        return allowsAll(constraintsFor(mob), position);
    }

    /**
     * Clamp this tick's velocity so travel cannot carry a managed member out
     * of an event's hard boundary. This runs after AI output and before
     * {@code LivingEntity.travel}.
     */
    public static void enforceMovementConstraints(Mob mob) {
        enforceMovementConstraints(mob, constraintsFor(mob));
    }

    public static void enforceMovementConstraints(Mob mob, List<ContextConstraint> constraints) {
        if (constraints.isEmpty() || mob.isPassenger()) {
            return;
        }

        Vec3 position = mob.position();
        Vec3 delta = mob.getDeltaMovement();
        if (allowsAll(constraints, position.add(delta))) {
            return;
        }

        Vec3 horizontalOnly = new Vec3(delta.x, 0.0D, delta.z);
        if (allowsAll(constraints, position.add(horizontalOnly))) {
            mob.setDeltaMovement(horizontalOnly);
            return;
        }

        Vec3 verticalOnly = new Vec3(0.0D, delta.y, 0.0D);
        if (allowsAll(constraints, position.add(verticalOnly))) {
            mob.setDeltaMovement(verticalOnly);
            return;
        }

        mob.setDeltaMovement(Vec3.ZERO);
    }

    /**
     * Post-step safety net. The pre-travel velocity clamp already prevents
     * normal Brain/navigation movement from leaving; this projects the final
     * position back onto the boundary if colliding/pushing still moved it out.
     */
    public static void enforcePositionConstraints(Mob mob) {
        enforcePositionConstraints(mob, constraintsFor(mob));
    }

    public static void enforcePositionConstraints(Mob mob, List<ContextConstraint> constraints) {
        if (constraints.isEmpty() || mob.isPassenger()) {
            return;
        }

        Vec3 position = mob.position();
        if (allowsAll(constraints, position)) {
            return;
        }

        for (int iteration = 0; iteration < 8; iteration++) {
            boolean changed = false;
            for (ContextConstraint constraint : constraints) {
                if (constraint.allows(position)) {
                    continue;
                }

                Vec3 offset = position.subtract(constraint.center());
                double length = offset.length();
                if (length < 1.0E-6D || constraint.radius() <= 0.0D) {
                    position = constraint.center();
                } else {
                    position = constraint.center().add(offset.scale(constraint.radius() / length));
                }
                changed = true;
            }

            if (!changed) {
                break;
            }
        }

        mob.setPos(position.x, position.y, position.z);
    }

    private static boolean allowsAll(List<ContextConstraint> constraints, Vec3 position) {
        for (ContextConstraint constraint : constraints) {
            if (!constraint.allows(position)) {
                return false;
            }
        }

        return true;
    }
}
