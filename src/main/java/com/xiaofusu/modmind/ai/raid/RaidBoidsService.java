package com.xiaofusu.modmind.ai.raid;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MovementOverlaySupport;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.phys.Vec3;

/** Raid squad formation, separation and flank steering. */
final class RaidBoidsService {
    private static final double NEIGHBOR_RADIUS = 12.0D;
    private static final double SEPARATION_RADIUS = 3.0D;
    private static final double FORMATION_SPACING = 1.4D;

    private RaidBoidsService() {
    }

    static void apply(Mob mob) {
        if (!(mob instanceof Raider raider)
                || !MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !MobMindConfig.ENABLE_RAID_BOIDS.getAsBoolean()
                || !RaidSquadService.isMember(mob)
                || !ActivationEngine.isFullDetail(mob)
                || !MovementOverlaySupport.canApply(mob)
                || mob.horizontalCollision
                || !(mob.level() instanceof ServerLevel level)) {
            return;
        }

        boolean brainActive = ActivationEngine.isActive(mob);
        boolean following = raider.getTarget() == null && RaidSquadService.isSharedGoalRunning(raider);
        if (!brainActive && !following) {
            return;
        }

        if (mob instanceof SpellcasterIllager spellcaster
                && IllagerAccess.spellCastingTicks(spellcaster) > 0) {
            return;
        }

        if (mob instanceof Ravager ravager && IllagerAccess.isRavagerImmobile(ravager)) {
            return;
        }

        List<Raider> squad = RaidSquadService.squadMembers(mob);
        if (squad.size() <= 1) {
            return;
        }

        List<Raider> neighbors = new ArrayList<>();
        for (Raider other : squad) {
            if (other != mob
                    && !other.isRemoved()
                    && other.isAlive()
                    && other.level() == level
                    && ActivationEngine.isFullDetail(other)
                    && mob.distanceToSqr(other) <= NEIGHBOR_RADIUS * NEIGHBOR_RADIUS) {
                neighbors.add(other);
            }
        }

        if (neighbors.isEmpty()) {
            return;
        }

        neighbors.sort(Comparator.comparingInt(Entity::getId));
        int limit = Math.min(MobMindConfig.BOIDS_MAX_NEIGHBORS.getAsInt(), neighbors.size());
        Vec3 separation = Vec3.ZERO;
        Vec3 centroid = Vec3.ZERO;
        Vec3 alignment = Vec3.ZERO;
        int cohesionCount = 0;

        for (int index = 0; index < limit; index++) {
            Raider other = neighbors.get(index);
            double dx = mob.getX() - other.getX();
            double dz = mob.getZ() - other.getZ();
            double distanceSq = dx * dx + dz * dz;
            if (distanceSq < SEPARATION_RADIUS * SEPARATION_RADIUS) {
                double distance = Math.sqrt(distanceSq);
                if (distance < 1.0E-4D) {
                    double sign = (mob.getId() & 1) == 0 ? 1.0D : -1.0D;
                    separation = separation.add(sign, 0.0D, 0.0D);
                } else {
                    double weight = (SEPARATION_RADIUS - distance) / SEPARATION_RADIUS;
                    separation = separation.add(dx / distance * weight, 0.0D, dz / distance * weight);
                }
            }

            centroid = centroid.add(other.getX(), other.getY(), other.getZ());
            Vec3 velocity = other.getDeltaMovement();
            double horizontal = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
            if (horizontal > 1.0E-4D) {
                alignment = alignment.add(velocity.x / horizontal, 0.0D, velocity.z / horizontal);
            }
            cohesionCount++;
        }

        Vec3 steering = separation;
        if (cohesionCount > 0) {
            Vec3 center = centroid.scale(1.0D / cohesionCount);
            Vec3 toCenter = new Vec3(center.x - mob.getX(), 0.0D, center.z - mob.getZ());
            double centerDistance = Math.sqrt(toCenter.x * toCenter.x + toCenter.z * toCenter.z);
            if (centerDistance > 1.0E-4D) {
                steering = steering.add(
                        toCenter.x / centerDistance * 0.5D,
                        0.0D,
                        toCenter.z / centerDistance * 0.5D);
            }

            if (alignment.lengthSqr() > 1.0E-6D) {
                steering = steering.add(alignment.scale(0.15D));
            }
        }

        LivingEntity target = raider.getTarget();
        if (!brainActive && target == null) {
            steering = steering.add(formationSteering(mob, squad));
        }

        RaidRoleService.Role role = RaidRoleService.roleOf(raider);
        if (role != null && role.kind() == RaidRoleKind.FLANK && target != null
                && !mob.isWithinMeleeAttackRange(target)) {
            steering = steering.add(flankSteering(mob, target, squad));
        }

        double length = steering.length();
        if (length < 1.0E-4D) {
            return;
        }

        double strength = MobMindConfig.BOIDS_STRENGTH.getAsDouble() * Math.min(1.0D, length);
        MovementOverlaySupport.applyHorizontalPush(mob, steering.x, steering.z, strength);
    }

    private static Vec3 formationSteering(Mob mob, List<Raider> squad) {
        var waypoint = RaidSquadService.currentWaypoint(mob);
        if (waypoint == null) {
            return Vec3.ZERO;
        }

        int slot = squad.indexOf(mob);
        if (slot < 0) {
            return Vec3.ZERO;
        }

        double side = (slot % 2 == 0 ? 1.0D : -1.0D) * (1.0D + slot / 2) * FORMATION_SPACING;
        Vec3 toward = new Vec3(waypoint.getX() + 0.5D - mob.getX(), 0.0D, waypoint.getZ() + 0.5D - mob.getZ());
        double length = Math.sqrt(toward.x * toward.x + toward.z * toward.z);
        if (length < 1.0E-4D) {
            return Vec3.ZERO;
        }

        double fade = Math.min(1.0D, Math.max(0.0D, (length - 3.0D) / 6.0D));
        if (fade <= 0.0D) {
            return Vec3.ZERO;
        }

        double rightX = -toward.z / length;
        double rightZ = toward.x / length;
        Vec3 want = new Vec3(
                waypoint.getX() + 0.5D + rightX * side - mob.getX(),
                0.0D,
                waypoint.getZ() + 0.5D + rightZ * side - mob.getZ());
        double wantLength = Math.sqrt(want.x * want.x + want.z * want.z);
        if (wantLength < 1.0E-4D) {
            return Vec3.ZERO;
        }

        double weight = Math.min(0.5D, wantLength) * fade;
        return new Vec3(want.x / wantLength * weight, 0.0D, want.z / wantLength * weight);
    }

    private static Vec3 flankSteering(Mob mob, LivingEntity target, List<Raider> squad) {
        double dx = target.getX() - mob.getX();
        double dz = target.getZ() - mob.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            return Vec3.ZERO;
        }

        int slot = Math.max(0, squad.indexOf(mob));
        double side = (slot & 1) == 0 ? 1.0D : -1.0D;
        return new Vec3(-dz / length * side, 0.0D, dx / length * side);
    }
}
