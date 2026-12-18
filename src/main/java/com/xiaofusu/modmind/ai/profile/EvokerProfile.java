package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.FloatDriver;
import com.xiaofusu.modmind.ai.driver.EvokerCombatDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager.IllagerSpell;
import org.jspecify.annotations.Nullable;

/**
 * Evoker profile: while a target exists and no vanilla raid/patrol movement
 * goal owns the route, the Brain adds avoidance and bounded positioning. The
 * three vanilla no-flag spell goals keep their own timers, effects and
 * intervals; no raid role is assigned.
 */
public final class EvokerProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof Evoker evoker)
                || !MobMindConfig.ENABLE_EVOKER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return false;
        }

        return this.isCombatContext(evoker);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof Evoker evoker)
                || !MobMindConfig.ENABLE_EVOKER.getAsBoolean()
                || !MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()) {
            return true;
        }

        return !this.isCombatContext(evoker);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        Evoker evoker = (Evoker)mob;
        return List.of(new FloatDriver(mob), new EvokerCombatDriver(evoker, captureSpell(evoker)));
    }

    private boolean isCombatContext(Evoker evoker) {
        return !IllagerAccess.isVanillaRaidMoveGoalRunning(evoker)
                && IllagerAccess.hasUsableRaidContext(evoker);
    }

    static @Nullable IllagerSpell captureSpell(SpellcasterIllager mob) {
        return IllagerAccess.spellCastingTicks(mob) > 0 ? IllagerAccess.currentSpell(mob) : null;
    }
}
