package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MovementOverlay;
import com.xiaofusu.modmind.ai.MovementOverlaySupport;
import com.xiaofusu.modmind.ai.profile.ZombieProfile;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.jspecify.annotations.Nullable;

/**
 * Group-follow movement anchor (群体随行): a bounded horizontal pull toward an
 * already existing vanilla zombie leader. Join radius 16, leave radius 24;
 * only the full detail layer participates. It does not assign roles, share
 * targets, read the leader's target or change attack timing.
 */
public final class ZombieLeaderOverlay implements MovementOverlay {
    private static final double LEAVE_RADIUS = 24.0D;
    private static final double LEAVE_RADIUS_SQ = LEAVE_RADIUS * LEAVE_RADIUS;
    private static final double PULL_START_DISTANCE = 16.0D;
    private static final double PULL_START_DISTANCE_SQ = PULL_START_DISTANCE * PULL_START_DISTANCE;
    private static final int SEARCH_INTERVAL = 20;

    private @Nullable Zombie leader;
    private int searchCooldown;

    @Override
    public void apply(Mob mob) {
        if (!MobMindConfig.ENABLE_ZOMBIE_LEADER_FOLLOW.getAsBoolean()
                || !(mob instanceof Zombie zombie)
                || !ZombieProfile.supportsLeaderFollow(zombie)
                || !ActivationEngine.isFullDetail(mob)) {
            this.leader = null;
            return;
        }

        if (this.leader != null) {
            boolean invalid = this.leader.level() != mob.level()
                    || !ZombieLeaderService.isEligibleLeader(this.leader)
                    || mob.distanceToSqr(this.leader) > LEAVE_RADIUS_SQ;
            if (invalid) {
                this.leader = null;
            }
        }

        if (this.searchCooldown > 0) {
            this.searchCooldown--;
        } else if (this.leader == null) {
            this.leader = ZombieLeaderService.findLeader(mob, ZombieLeaderService.joinRadius());
            this.searchCooldown = SEARCH_INTERVAL;
        }

        if (this.leader == null || !MovementOverlaySupport.canApply(mob)) {
            return;
        }

        double directionX = this.leader.getX() - mob.getX();
        double directionZ = this.leader.getZ() - mob.getZ();
        double distanceSq = directionX * directionX + directionZ * directionZ;
        if (distanceSq <= PULL_START_DISTANCE_SQ) {
            return;
        }

        double distance = Math.sqrt(distanceSq);
        double ramp = Math.min(1.0D, (distance - PULL_START_DISTANCE) / 4.0D);
        double strength = MobMindConfig.ZOMBIE_LEADER_FOLLOW_STRENGTH.getAsDouble() * ramp;
        MovementOverlaySupport.applyHorizontalPush(mob, directionX, directionZ, strength);
    }
}
