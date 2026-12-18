package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.WitchThrowDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.raid.Raider;

/**
 * Witch profile: a target that is a player or a Raider, no vanilla raid
 * movement goal and a usable raid/leader context (or no raid). The deterministic
 * self-drink policy is a narrow aiStep redirect, not a Goal driver, so the
 * vanilla drinking flow and state remain intact. Witches receive no raid role.
 */
public final class WitchProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Witch witch)
                || !MobMindConfig.ENABLE_WITCH.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return this.isCombatContext(witch);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Witch witch)
                || !MobMindConfig.ENABLE_WITCH.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isCombatContext(witch);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new FloatDriver(mob), new WitchThrowDriver((Witch)mob));
    }

    private boolean isCombatContext(Witch witch) {
        LivingEntity target = witch.getTarget();
        if (!(target instanceof Player) && !(target instanceof Raider)) {
            return false;
        }

        return !IllagerAccess.isVanillaRaidMoveGoalRunning(witch)
                && IllagerAccess.hasUsableRaidContext(witch);
    }
}
