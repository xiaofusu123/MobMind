package com.xiaofusu.modmind.ai.driver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.MovementOverlay;
import com.xiaofusu.modmind.ai.MovementOverlaySupport;
import com.xiaofusu.modmind.ai.context.TrialMemberContext;
import com.xiaofusu.modmind.ai.context.TrialSpawnerContextProvider;
import com.xiaofusu.modmind.ai.profile.ZombieProfile;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

/**
 * Bounded separation for adult zombie, husk and zombie villager agents. The
 * neighbor set is the active-agent snapshot of the same level and profile;
 * it is never a world entity scan and never creates a path or decision.
 * Active members of the same trial spawner are preferred among neighbors.
 */
public final class BoidsOverlay implements MovementOverlay {
    private static final double NEIGHBOR_RADIUS = 3.0D;
    private static final double NEIGHBOR_RADIUS_SQ = NEIGHBOR_RADIUS * NEIGHBOR_RADIUS;
    private static final double MAX_VERTICAL_DELTA = 1.0D;

    @Override
    public void apply(Mob mob) {
        if (!MobMindConfig.ENABLE_ZOMBIE_BOIDS.getAsBoolean()
                || !(mob instanceof Zombie zombie)
                || !ZombieProfile.supportsBoids(zombie)
                || !ActivationEngine.isFullDetail(mob)
                || !MovementOverlaySupport.canApply(mob)
                || !(mob.level() instanceof ServerLevel level)) {
            return;
        }

        MobProfile profile = MobProfiles.get(mob.getType());
        TrialMemberContext ownTrial = TrialSpawnerContextProvider.memberContextOf(mob);
        List<Mob> sameCage = new ArrayList<>();
        List<Mob> otherCages = new ArrayList<>();
        for (Mob other : ActivationEngine.activeMobs(level)) {
            if (other == mob
                    || other.isRemoved()
                    || !other.isAlive()
                    || other.level() != level
                    || MobProfiles.get(other.getType()) != profile
                    || !(other instanceof Zombie otherZombie)
                    || !ZombieProfile.supportsBoids(otherZombie)) {
                continue;
            }

            double dx = mob.getX() - other.getX();
            double dy = mob.getY() - other.getY();
            double dz = mob.getZ() - other.getZ();
            if (dx * dx + dz * dz >= NEIGHBOR_RADIUS_SQ || Math.abs(dy) > MAX_VERTICAL_DELTA) {
                continue;
            }

            if (!ActivationEngine.isFullDetail(other)) {
                continue;
            }

            if (ownTrial != null) {
                TrialMemberContext otherTrial = TrialSpawnerContextProvider.memberContextOf(other);
                if (otherTrial != null
                        && otherTrial.spawner().spawnerPos().equals(ownTrial.spawner().spawnerPos())) {
                    sameCage.add(other);
                    continue;
                }
            }

            otherCages.add(other);
        }

        if (sameCage.isEmpty() && otherCages.isEmpty()) {
            return;
        }

        sameCage.sort(Comparator.comparingInt(Entity::getId));
        otherCages.sort(Comparator.comparingInt(Entity::getId));
        List<Mob> neighbors = new ArrayList<>(sameCage.size() + otherCages.size());
        neighbors.addAll(sameCage);
        neighbors.addAll(otherCages);
        int limit = Math.min(MobMindConfig.BOIDS_MAX_NEIGHBORS.getAsInt(), neighbors.size());
        Vec3 push = Vec3.ZERO;
        for (int index = 0; index < limit; index++) {
            Mob other = neighbors.get(index);
            double dx = mob.getX() - other.getX();
            double dz = mob.getZ() - other.getZ();
            double distanceSq = dx * dx + dz * dz;
            if (distanceSq < 1.0E-4D) {
                double sign = (mob.getId() & 1) == 0 ? 1.0D : -1.0D;
                push = push.add(sign, 0.0D, 0.0D);
            } else {
                double distance = Math.sqrt(distanceSq);
                double weight = (NEIGHBOR_RADIUS - distance) / NEIGHBOR_RADIUS;
                push = push.add(dx / distance * weight, 0.0D, dz / distance * weight);
            }
        }

        double length = push.length();
        if (length < 1.0E-4D) {
            return;
        }

        double strength = MobMindConfig.BOIDS_STRENGTH.getAsDouble()
                * Math.min(1.0D, length);
        MovementOverlaySupport.applyHorizontalPush(mob, push.x, push.z, strength);
    }
}
