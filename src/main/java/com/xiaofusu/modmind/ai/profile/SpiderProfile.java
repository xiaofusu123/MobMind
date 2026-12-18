package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.SpiderCombatDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.spider.Spider;

/**
 * Spider/cave spider profile. The Brain takes over only at
 * {@code getLightLevelDependentMagicValue() < 0.5F}, which leaves the vanilla
 * SpiderTargetGoal brightness rule and SpiderAttackGoal's random bright-target
 * clear untouched while the profile is released. Riding/vehicle states are
 * excluded by the shared ActivationEngine gates.
 */
public final class SpiderProfile implements MobProfile {
    private static final float BRIGHT_LIGHT_LEVEL = 0.5F;

    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Spider spider)
                || !MobMindConfig.ENABLE_SPIDER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return !this.isBright(spider);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Spider spider)
                || !MobMindConfig.ENABLE_SPIDER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return this.isBright(spider);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Spider spider = (Spider)mob;
        return List.of(new FloatDriver(spider), new SpiderCombatDriver(spider));
    }

    private boolean isBright(Spider spider) {
        return spider.getLightLevelDependentMagicValue() >= BRIGHT_LIGHT_LEVEL;
    }
}
