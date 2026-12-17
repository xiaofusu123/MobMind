package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.driver.PhantomSweepDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Phantom;

/**
 * Phantom profile: only the SWOOP phase with a live target is taken over.
 * CIRCLE, the anchor/strategy goals, target scanning, size scaling, cat
 * scanning and the hit/cancel semantics remain vanilla-equivalent through
 * {@code PhantomSweepDriver}; CIRCLE always releases back to vanilla.
 */
public final class PhantomProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Phantom phantom)
                || !MobMindConfig.ENABLE_PHANTOM.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return phantom.attackPhase == Phantom.AttackPhase.SWOOP;
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Phantom phantom)
                || !MobMindConfig.ENABLE_PHANTOM.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return phantom.attackPhase != Phantom.AttackPhase.SWOOP;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new PhantomSweepDriver((Phantom)mob));
    }
}
