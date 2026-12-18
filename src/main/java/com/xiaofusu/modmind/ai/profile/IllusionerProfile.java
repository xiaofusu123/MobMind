package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.IllusionerCombatDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Illusioner;

/**
 * Illusioner profile: bow in either hand, valid target, and no vanilla
 * raid/patrol movement goal active. Casting preempts the bow inside the driver;
 * the profile never receives raid roles.
 */
public final class IllusionerProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Illusioner illusioner)
                || !MobMindConfig.ENABLE_ILLUSIONER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return this.isCombatContext(illusioner);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Illusioner illusioner)
                || !MobMindConfig.ENABLE_ILLUSIONER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isCombatContext(illusioner);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Illusioner illusioner = (Illusioner)mob;
        return List.of(
                new FloatDriver(mob),
                new IllusionerCombatDriver(illusioner, EvokerProfile.captureSpell(illusioner)));
    }

    private boolean isCombatContext(Illusioner illusioner) {
        return IllagerAccess.hasBowInEitherHand(illusioner)
                && !IllagerAccess.isVanillaRaidMoveGoalRunning(illusioner)
                && IllagerAccess.hasUsableRaidContext(illusioner);
    }
}
