package com.xiaofusu.modmind.ai.goal;

import net.minecraft.world.entity.ai.goal.target.NearestHealableRaiderTargetGoal;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.raid.Raider;

/**
 * Installs {@link WitchHealTargetGoal} once per witch, preserving the vanilla
 * goal priority and binding it to the Witch field that aiStep uses for the
 * heal cooldown / attack-player linkage. The replacement is always installed;
 * when the profile is disabled the goal falls back to super.findTarget().
 */
public final class WitchTargeting {
    private WitchTargeting() {
    }

    public static void install(Witch witch) {
        for (var wrapped : witch.targetSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof WitchHealTargetGoal) {
                return;
            }
        }

        NearestHealableRaiderTargetGoal<Raider> original = witch.healRaidersGoal;
        if (original == null) {
            return;
        }

        witch.targetSelector.removeGoal(original);
        WitchHealTargetGoal replacement = new WitchHealTargetGoal(witch);
        witch.healRaidersGoal = replacement;
        witch.targetSelector.addGoal(2, replacement);
    }
}
