package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.CreeperCombatDriver;
import com.xiaofusu.modmind.ai.driver.FloatDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;

/**
 * Creeper profile: approach and stand-off only. The Brain replaces the
 * MOVE/LOOK melee and swell goals with equivalent drivers; explosion timing,
 * swell value, ignition, lightning charge, fall-damage swell, goat filtering,
 * cat/ocelot avoidance, target selection and all entity callbacks stay vanilla.
 */
public final class CreeperProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        return mob instanceof Creeper
                && MobMindConfig.ENABLE_CREEPER.getAsBoolean()
                && MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean();
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        return !(mob instanceof Creeper)
                || !MobMindConfig.ENABLE_CREEPER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean();
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Creeper creeper = (Creeper)mob;
        return List.of(new FloatDriver(creeper), new CreeperCombatDriver(creeper));
    }
}
