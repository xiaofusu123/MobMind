package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.MovementOverlay;
import com.xiaofusu.modmind.ai.driver.BoidsOverlay;
import com.xiaofusu.modmind.ai.driver.DrownedCombatDriver;
import com.xiaofusu.modmind.ai.driver.ZombieLeaderOverlay;
import com.xiaofusu.modmind.ai.driver.ZombieCombatDriver;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombieVillager;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;

/**
 * GoalSelector profile for zombie, husk, drowned, zombie villager and
 * zombified piglin. Target selection, reinforcements, conversion, anger,
 * break-door and callbacks remain vanilla; the Brain only preserves the
 * melee/spear/trident and water-approach mechanics of the disabled goals.
 */
public final class ZombieProfile implements MobProfile {
    public static boolean supportsBoids(Mob mob) {
        return mob instanceof Zombie zombie
                && !zombie.isBaby()
                && !(zombie instanceof Drowned)
                && !(zombie instanceof ZombifiedPiglin);
    }

    public static boolean supportsLeaderFollow(Mob mob) {
        return supportsBoids(mob);
    }

    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Zombie zombie) || !MobMindConfig.ENABLE_ZOMBIE.getAsBoolean()) {
            return false;
        }

        return !this.isExcludedState(zombie) && this.isTargetAllowed(zombie);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Zombie zombie) || !MobMindConfig.ENABLE_ZOMBIE.getAsBoolean()) {
            return true;
        }

        return this.isExcludedState(zombie) || !this.isTargetAllowed(zombie);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Zombie zombie = (Zombie)mob;
        if (zombie instanceof Drowned drowned) {
            return List.of(new DrownedCombatDriver(drowned));
        }

        return List.of(new ZombieCombatDriver(zombie, 1.0D));
    }

    @Override
    public List<MovementOverlay> createOverlays(Mob mob) {
        if (supportsBoids(mob)) {
            return List.of(new BoidsOverlay(), new ZombieLeaderOverlay());
        }

        return List.of();
    }

    @Override
    public boolean isTargetValid(Mob mob, LivingEntity target) {
        if (!(mob instanceof Zombie zombie) || !MobProfile.super.isTargetValid(mob, target)) {
            return false;
        }

        if (zombie instanceof Drowned drowned && !drowned.okTarget(target)) {
            return false;
        }

        if (zombie instanceof ZombifiedPiglin piglin) {
            return zombie.level() instanceof ServerLevel serverLevel && piglin.isAngryAt(target, serverLevel);
        }

        return true;
    }

    private boolean isExcludedState(Zombie zombie) {
        if (zombie.isBaby() || zombie.isUnderWaterConverting()) {
            return true;
        }

        return zombie instanceof ZombieVillager villager && villager.isConverting();
    }

    private boolean isTargetAllowed(Zombie zombie) {
        LivingEntity target = zombie.getTarget();
        if (target == null || !target.isAlive() || target.level() != zombie.level()) {
            return false;
        }

        if (zombie instanceof Drowned drowned && !drowned.okTarget(target)) {
            return false;
        }

        if (zombie instanceof ZombifiedPiglin piglin) {
            return zombie.level() instanceof ServerLevel serverLevel && piglin.isAngryAt(target, serverLevel);
        }

        return true;
    }
}
