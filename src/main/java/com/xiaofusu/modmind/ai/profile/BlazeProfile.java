package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.driver.BlazeAttackDriver;
import com.xiaofusu.modmind.ai.driver.BlazeMovementDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Blaze;

public final class BlazeProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        return mob instanceof Blaze && MobMindConfig.ENABLE_BLAZE.getAsBoolean();
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        return !(mob instanceof Blaze) || !MobMindConfig.ENABLE_BLAZE.getAsBoolean();
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Blaze blaze = (Blaze) mob;
        BlazeAttackDriver attack = new BlazeAttackDriver(blaze);
        return List.of(attack, new BlazeMovementDriver(blaze, attack));
    }
}
