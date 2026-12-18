package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.VindicatorCombatDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Vindicator;

/**
 * Vindicator profile: non-Johnny, non-patrolling members with a live raid
 * leader (or outside a raid) may take over while using a ground path and an
 * empty hand or axe. Johnny and patrol behavior remain vanilla. In an active
 * raid, the Brain releases at a wooden/copper door so the vanilla break/open
 * goals keep their original race (the flagless open goal would otherwise
 * always run before the Brain host goal and suppress breaking).
 */
public final class VindicatorProfile implements MobProfile {
    private static final List<RaidRoleKind> RAID_ROLES =
            List.of(RaidRoleKind.PRESSURE, RaidRoleKind.FLANK);

    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Vindicator vindicator)
                || !MobMindConfig.ENABLE_VINDICATOR.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return this.isAllowedState(vindicator);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Vindicator vindicator)
                || !MobMindConfig.ENABLE_VINDICATOR.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isAllowedState(vindicator);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new FloatDriver(mob), new VindicatorCombatDriver((Vindicator)mob));
    }

    @Override
    public List<RaidRoleKind> allowedRaidRoles(Mob mob) {
        return RAID_ROLES;
    }

    @Override
    public RaidRoleKind chooseRaidRole(Mob mob, int orderIndex, int groupSize) {
        return orderIndex == 0 ? RaidRoleKind.PRESSURE : RaidRoleKind.FLANK;
    }

    private boolean isAllowedState(Vindicator vindicator) {
        if (IllagerAccess.isJohnny(vindicator)
                || IllagerAccess.isInPatrolContext(vindicator)
                || !IllagerAccess.hasGroundNavigation(vindicator)
                || !IllagerAccess.hasAllowedVindicatorWeapon(vindicator)
                || IllagerAccess.isInRaidDoorContext(vindicator)
                || IllagerAccess.isVanillaRaidMoveGoalRunning(vindicator)) {
            return false;
        }

        return IllagerAccess.hasUsableRaidContext(vindicator);
    }
}
