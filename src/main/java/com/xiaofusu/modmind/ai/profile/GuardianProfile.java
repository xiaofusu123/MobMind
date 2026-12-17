package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.driver.GuardianBeamDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.ElderGuardian;
import net.minecraft.world.entity.monster.Guardian;

/**
 * Guardian/elder guardian profile. Only a target-having guardian in water is
 * taken over; the vanilla beam goal owns MOVE/LOOK while a target exists, so
 * no approach or combat movement is added. Elder guardians stay inside their
 * vanilla 16 block home. The Beam driver reproduces the vanilla attack state
 * machine; water navigation and GuardianMoveControl are left in place.
 */
public final class GuardianProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Guardian guardian)
                || !MobMindConfig.ENABLE_GUARDIAN.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return this.isEligibleState(guardian);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Guardian guardian)
                || !MobMindConfig.ENABLE_GUARDIAN.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isEligibleState(guardian);
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new GuardianBeamDriver((Guardian)mob));
    }

    private boolean isEligibleState(Guardian guardian) {
        if (!guardian.isInWater()) {
            return false;
        }

        if (guardian instanceof ElderGuardian elder) {
            return elder.hasHome() && elder.isWithinHome();
        }

        return true;
    }
}
