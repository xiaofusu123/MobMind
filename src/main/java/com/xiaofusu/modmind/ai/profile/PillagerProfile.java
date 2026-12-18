package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.PillagerCombatDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Pillager;

/**
 * Pillager profile: a non-patrolling, targeted pillager holding a usable
 * crossbow fights individually. Raid membership with a live wave leader and a
 * member with its own target may additionally receive HOLD_RANGE, never
 * PRESSURE or FLANK. Patrols and
 * raid banner/march/celebration goals are left to vanilla.
 */
public final class PillagerProfile implements MobProfile {
    private static final List<RaidRoleKind> RAID_ROLES = List.of(RaidRoleKind.HOLD_RANGE);

    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Pillager pillager)
                || !MobMindConfig.ENABLE_PILLAGER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return IllagerAccess.hasUsableCrossbow(pillager) && this.isCombatContext(pillager);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Pillager pillager)
                || !MobMindConfig.ENABLE_PILLAGER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !IllagerAccess.hasUsableCrossbow(pillager) || !this.isCombatContext(pillager);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new FloatDriver(mob), new PillagerCombatDriver((Pillager)mob));
    }

    @Override
    public List<RaidRoleKind> allowedRaidRoles(Mob mob) {
        return RAID_ROLES;
    }

    @Override
    public RaidRoleKind chooseRaidRole(Mob mob, int orderIndex, int groupSize) {
        return RaidRoleKind.HOLD_RANGE;
    }

    private boolean isCombatContext(Pillager pillager) {
        if (IllagerAccess.isInPatrolContext(pillager)
                || IllagerAccess.isVanillaRaidMoveGoalRunning(pillager)) {
            return false;
        }

        return IllagerAccess.hasUsableRaidContext(pillager);
    }
}
