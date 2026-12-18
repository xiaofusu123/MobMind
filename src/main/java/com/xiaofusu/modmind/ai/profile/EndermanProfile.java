package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.driver.EndermanMeleeDriver;
import com.xiaofusu.modmind.ai.driver.FloatDriver;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Enderman combat-approach profile. Vanilla freezing, teleporting, block
 * carrying, daylight target clearing and neutral-anger rules are untouched.
 */
public final class EndermanProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        return mob instanceof EnderMan enderman
                && MobMindConfig.ENABLE_ENDERMAN.getAsBoolean()
                && !isLookedAtFreeze(enderman);
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        return !(mob instanceof EnderMan enderman)
                || !MobMindConfig.ENABLE_ENDERMAN.getAsBoolean()
                || isLookedAtFreeze(enderman);
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        return List.of(new FloatDriver(mob), new EndermanMeleeDriver((EnderMan) mob));
    }

    @Override
    public boolean supportsContextConstraints(Mob mob, List<ContextConstraint> constraints) {
        // Enderman teleport callbacks change position outside navigation and
        // velocity, so the shared movement guard cannot guarantee a radius.
        return false;
    }

    @Override
    public Object captureTargetRestoreState(Mob mob) {
        EnderMan enderman = (EnderMan) mob;
        return new TargetRestoreState(enderman.targetChangeTime, enderman.hasBeenStaredAt());
    }

    @Override
    public void restoreTarget(Mob mob, LivingEntity target, @Nullable Object restoreState) {
        EnderMan enderman = (EnderMan) mob;
        enderman.setTarget(target);
        if (enderman.getTarget() != target || !(restoreState instanceof TargetRestoreState state)) {
            return;
        }

        enderman.targetChangeTime = state.targetChangeTime();
        if (state.staredAt()) {
            enderman.setBeingStaredAt();
        }
    }

    /**
     * Mirrors EnderMan.EndermanFreezeWhenLookedAt.canUse: player target, within
     * 16 blocks, and currently stared at by that player.
     */
    private static boolean isLookedAtFreeze(EnderMan enderman) {
        LivingEntity target = enderman.getTarget();
        return target instanceof Player player
                && target.distanceToSqr(enderman) <= 256.0D
                && enderman.isBeingStaredBy(player);
    }

    private record TargetRestoreState(int targetChangeTime, boolean staredAt) {
    }
}
