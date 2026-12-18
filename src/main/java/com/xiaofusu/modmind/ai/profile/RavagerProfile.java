package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.RavagerCombatDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ravager;

/**
 * Ravager profile: an unridden ravager with a target takes over only when no
 * vanilla raid/patrol movement goal owns its route and it is not already in an
 * attack/stun/roar immobile state. Raid organisation grants only PRESSURE.
 */
public final class RavagerProfile implements MobProfile {
    private static final List<RaidRoleKind> RAID_ROLES = List.of(RaidRoleKind.PRESSURE);

    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Ravager ravager)
                || !MobMindConfig.ENABLE_RAVAGER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return !IllagerAccess.isRavagerImmobile(ravager) && this.isCombatContext(ravager);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Ravager ravager)
                || !MobMindConfig.ENABLE_RAVAGER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isCombatContext(ravager);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new FloatDriver(mob), new RavagerCombatDriver((Ravager)mob));
    }

    @Override
    public List<RaidRoleKind> allowedRaidRoles(Mob mob) {
        return RAID_ROLES;
    }

    @Override
    public RaidRoleKind chooseRaidRole(Mob mob, int orderIndex, int groupSize) {
        return RaidRoleKind.PRESSURE;
    }

    private boolean isCombatContext(Ravager ravager) {
        return !IllagerAccess.isVanillaRaidMoveGoalRunning(ravager)
                && IllagerAccess.hasUsableRaidContext(ravager);
    }
}
