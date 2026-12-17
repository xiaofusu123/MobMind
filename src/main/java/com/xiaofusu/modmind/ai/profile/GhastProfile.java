package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.driver.GhastFlightDriver;
import com.xiaofusu.modmind.ai.driver.GhastLookDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ghast;

public final class GhastProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        return mob instanceof Ghast && MobMindConfig.ENABLE_GHAST.getAsBoolean();
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        return !(mob instanceof Ghast) || !MobMindConfig.ENABLE_GHAST.getAsBoolean();
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Ghast ghast = (Ghast) mob;
        return List.of(new GhastFlightDriver(ghast), new GhastLookDriver(ghast));
    }
}
