package com.xiaofusu.modmind.nativeai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Independent native-Brain adapter route. It never installs a Goal host,
 * never disables Goal Flags, and never replaces Brain Activity/Behavior/
 * Memory/Sensor. Read-only context is always available; the bounded separation
 * overlay is enabled by default (config-gated) and is applied by the narrow
 * Mob.serverAiStep mixin after the profile gates pass.
 */
public final class NativeBrainManager {
    private static final double OVERLAY_NEIGHBOR_RADIUS = 3.0D;
    private static final double MAX_OVERLAY_SPEED_SQ = 0.0625D;
    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();

    private NativeBrainManager() {
    }

    public static void onMobJoin(ServerLevel level, Mob mob) {
        if (NativeBrainProfiles.get(mob.getType()) == null) {
            return;
        }

        levelState(level).candidates.add(mob);
    }

    public static void onMobLeave(ServerLevel level, Mob mob) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        state.candidates.remove(mob);
        state.agents.remove(mob);
    }

    public static void onLevelUnload(ServerLevel level) {
        LevelState state = LEVELS.remove(level);
        if (state != null) {
            state.agents.clear();
            state.candidates.clear();
        }
    }

    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        if (!MobMindConfig.ENABLE_NATIVE_READ_ONLY_CONTEXT.getAsBoolean()) {
            state.agents.clear();
            return;
        }

        int radius = MobMindConfig.ACTIVATION_RADIUS.getAsInt();
        double radiusSq = (double) radius * radius;
        double releaseSq = radiusSq * 1.25D * 1.25D;

        for (NativeBrainAgent agent : new ArrayList<>(state.agents.values())) {
            Mob mob = agent.mob;
            if (mob.isRemoved()
                    || mob.level() != level
                    || nearestPlayerDistanceSq(level, mob) > releaseSq) {
                state.agents.remove(mob);
            }
        }

        List<Mob> ordered = new ArrayList<>(state.candidates);
        ordered.sort(Comparator
                .comparingDouble((Mob mob) -> nearestPlayerDistanceSq(level, mob))
                .thenComparingInt(Entity::getId));

        int cap = MobMindConfig.MAX_ACTIVE_AGENTS_PER_LEVEL.getAsInt();
        for (Mob mob : ordered) {
            if (mob.isRemoved() || mob.level() != level) {
                state.candidates.remove(mob);
                state.agents.remove(mob);
                continue;
            }

            if (nearestPlayerDistanceSq(level, mob) > radiusSq) {
                state.agents.remove(mob);
                continue;
            }

            NativeBrainProfile profile = NativeBrainProfiles.get(mob.getType());
            if (profile == null || !profile.enabled()) {
                state.agents.remove(mob);
                continue;
            }

            NativeBrainAgent agent = state.agents.get(mob);
            if (agent == null) {
                if (state.agents.size() >= cap) {
                    continue;
                }

                agent = new NativeBrainAgent(mob, profile);
                state.agents.put(mob, agent);
            }

            try {
                agent.context = profile.read(mob);
            } catch (RuntimeException exception) {
                state.agents.remove(mob);
                MobMind.LOGGER.error(
                        "MobMind native context read failed for {} ({}); reverting to vanilla Brain",
                        mob.getType(),
                        mob.getId(),
                        exception);
            }
        }
    }

    /**
     * True when this entity has an active native adapter whose profile opts
     * into the shared event hard-constraint guard. Warden/Creaking remain
     * strictly read-only and return false.
     */
    public static boolean isConstraintManaged(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level)) {
            return false;
        }

        LevelState state = LEVELS.get(level);
        if (state == null) {
            return false;
        }

        NativeBrainAgent agent = state.agents.get(mob);
        return agent != null && agent.profile.supportsContextConstraints();
    }

    /**
     * Called at the tail of Mob.serverAiStep, after MoveControl output and
     * before LivingEntity.travel.
     */
    public static void applyOverlay(Mob mob) {
        if (!MobMindConfig.ENABLE_NATIVE_READ_ONLY_CONTEXT.getAsBoolean()
                || !MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean()) {
            return;
        }

        if (!(mob.level() instanceof ServerLevel level)) {
            return;
        }

        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        NativeBrainAgent agent = state.agents.get(mob);
        if (agent == null || agent.context == null) {
            return;
        }

        if (!agent.profile.enabled()) {
            state.agents.remove(mob);
            return;
        }

        // Refresh after the native Brain has run so activity/item/ride gates
        // reflect the current tick rather than the pre-tick snapshot.
        try {
            agent.context = agent.profile.read(mob);
        } catch (RuntimeException exception) {
            state.agents.remove(mob);
            MobMind.LOGGER.error(
                    "MobMind native context refresh failed for {} ({}); reverting to vanilla Brain",
                    mob.getType(),
                    mob.getId(),
                    exception);
            return;
        }

        if (!agent.profile.canApplyOverlay(mob, agent.context)) {
            return;
        }

        applyBoundedSeparation(mob);
    }

    private static void applyBoundedSeparation(Mob mob) {
        if (mob.isRemoved() || !mob.isAlive() || mob.isInWater() || mob.isInLava()) {
            return;
        }

        if (mob.getY() <= mob.level().getMinY() + 1.0D) {
            return;
        }

        List<ContextConstraint> constraints = ContextService.constraintsFor(mob);
        Vec3 currentDelta = mob.getDeltaMovement();
        double horizontalSpeedSq = currentDelta.x * currentDelta.x + currentDelta.z * currentDelta.z;
        if (horizontalSpeedSq > MAX_OVERLAY_SPEED_SQ) {
            return;
        }

        AABB area = mob.getBoundingBox().inflate(OVERLAY_NEIGHBOR_RADIUS, 1.0D, OVERLAY_NEIGHBOR_RADIUS);
        List<Mob> neighbors = mob.level().getEntitiesOfClass(
                Mob.class,
                area,
                other -> other != mob && other.isAlive() && other.getType() == mob.getType());
        if (neighbors.isEmpty()) {
            return;
        }

        int maxNeighbors = MobMindConfig.NATIVE_OVERLAY_MAX_NEIGHBORS.getAsInt();
        Vec3 push = Vec3.ZERO;
        int inspected = 0;
        for (Mob neighbor : neighbors) {
            if (inspected++ >= maxNeighbors) {
                break;
            }

            double dx = mob.getX() - neighbor.getX();
            double dz = mob.getZ() - neighbor.getZ();
            double distanceSq = dx * dx + dz * dz;
            if (distanceSq >= OVERLAY_NEIGHBOR_RADIUS * OVERLAY_NEIGHBOR_RADIUS) {
                continue;
            }

            if (distanceSq < 1.0E-4D) {
                // Coincident centers: deterministic, bounded direction choice.
                double sign = (mob.getId() & 1) == 0 ? 1.0D : -1.0D;
                push = push.add(sign, 0.0D, 0.0D);
            } else {
                double distance = Math.sqrt(distanceSq);
                double weight = (OVERLAY_NEIGHBOR_RADIUS - distance) / OVERLAY_NEIGHBOR_RADIUS;
                push = push.add(dx / distance * weight, 0.0D, dz / distance * weight);
            }
        }

        if (push.lengthSqr() < 1.0E-6D) {
            return;
        }

        double strength = MobMindConfig.NATIVE_OVERLAY_STRENGTH.getAsDouble();
        Vec3 add = push.normalize().scale(strength * Math.min(1.0D, push.length()));
        double nextX = currentDelta.x + add.x;
        double nextZ = currentDelta.z + add.z;
        if (nextX * nextX + nextZ * nextZ > MAX_OVERLAY_SPEED_SQ) {
            return;
        }

        Vec3 predictedDelta = add.scale(4.0D);
        if (!allowsAll(constraints, mob.getX() + predictedDelta.x, mob.getY(), mob.getZ() + predictedDelta.z)
                || !allowsAll(constraints, mob.getX() + add.x, mob.getY(), mob.getZ() + add.z)) {
            // Never let the overlay itself leave an event's hard boundary.
            return;
        }

        if (!mob.level().noCollision(mob, mob.getBoundingBox().move(predictedDelta))) {
            return;
        }

        BlockPos destination = BlockPos.containing(
                mob.getX() + predictedDelta.x,
                mob.getY(),
                mob.getZ() + predictedDelta.z);
        if (!mob.level().getFluidState(destination).isEmpty()) {
            return;
        }

        BlockPos support = destination.below();
        if (mob.level().getBlockState(support).getCollisionShape(mob.level(), support).isEmpty()) {
            // Do not push an entity off a ledge or into open air/liquid.
            return;
        }

        BlockState destinationState = mob.level().getBlockState(destination);
        if (destinationState.is(BlockTags.FIRE)) {
            return;
        }

        mob.setDeltaMovement(nextX, currentDelta.y, nextZ);
    }

    private static boolean allowsAll(
            List<ContextConstraint> constraints,
            double x,
            double y,
            double z) {
        for (ContextConstraint constraint : constraints) {
            if (!constraint.allows(x, y, z)) {
                return false;
            }
        }

        return true;
    }

    private static double nearestPlayerDistanceSq(ServerLevel level, Mob mob) {
        double nearest = Double.MAX_VALUE;
        for (var player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }

            nearest = Math.min(nearest, player.distanceToSqr(mob));
        }

        return nearest;
    }

    private static LevelState levelState(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new LevelState());
    }

    private static final class LevelState {
        final Set<Mob> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
        final Map<Mob, NativeBrainAgent> agents = new IdentityHashMap<>();
    }
}
