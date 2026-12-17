package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.ActivationEngine;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.jspecify.annotations.Nullable;

/**
 * Read-only resolution for the existing vanilla zombie leader. Identity is the
 * vanilla {@code minecraft:leader_zombie_bonus} attribute modifier; this
 * service never creates, promotes or modifies a leader and never reads its
 * combat target.
 */
public final class ZombieLeaderService {
    public static final Identifier LEADER_ZOMBIE_BONUS_ID =
            Identifier.withDefaultNamespace("leader_zombie_bonus");
    private static final double JOIN_RADIUS = 16.0D;

    private ZombieLeaderService() {
    }

    public static boolean isLeader(Zombie zombie) {
        AttributeInstance health = zombie.getAttribute(Attributes.MAX_HEALTH);
        return health != null && health.getModifier(LEADER_ZOMBIE_BONUS_ID) != null;
    }

    public static boolean isEligibleLeader(Zombie zombie) {
        if (zombie.isBaby()
                || zombie.isRemoved()
                || !zombie.isAlive()
                || zombie.isUnderWaterConverting()
                || !isLeader(zombie)
                || !ActivationEngine.isFullDetail(zombie)) {
            return false;
        }

        return !(zombie instanceof net.minecraft.world.entity.monster.zombie.ZombieVillager villager)
                || !villager.isConverting();
    }

    public static @Nullable Zombie findLeader(Mob member, double radius) {
        if (!(member.level() instanceof ServerLevel serverLevel) || radius <= 0.0D) {
            return null;
        }

        double radiusSq = radius * radius;
        Zombie nearest = null;
        double nearestDistanceSq = Double.MAX_VALUE;
        for (Zombie candidate : serverLevel.getEntitiesOfClass(
                Zombie.class,
                member.getBoundingBox().inflate(radius),
                candidate -> candidate != member && isEligibleLeader(candidate))) {
            double distanceSq = candidate.distanceToSqr(member);
            if (distanceSq <= radiusSq && distanceSq < nearestDistanceSq) {
                nearest = candidate;
                nearestDistanceSq = distanceSq;
            }
        }

        return nearest;
    }

    public static double joinRadius() {
        return JOIN_RADIUS;
    }
}
