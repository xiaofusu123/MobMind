package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Widens the Ghast's player target selection from the vanilla 4 block
 * vertical difference to 16 blocks while the Ghast profile is enabled.
 * The rest of the vanilla targeting goal is rebuilt identically.
 */
@Mixin(Ghast.class)
public abstract class GhastTargetingMixin {
    @Inject(method = "registerGoals", at = @At("TAIL"))
    private void mobmind$widenVerticalTargeting(CallbackInfo callback) {
        Ghast ghast = (Ghast) (Object) this;
        ghast.targetSelector.removeAllGoals(goal -> goal instanceof NearestAttackableTargetGoal<?>);
        ghast.targetSelector.addGoal(
                1,
                new NearestAttackableTargetGoal<>(
                        ghast,
                        Player.class,
                        10,
                        true,
                        false,
                        (target, level) -> Math.abs(target.getY() - ghast.getY())
                                <= (MobMindConfig.ENABLE_GHAST.getAsBoolean() ? 16.0D : 4.0D)));
    }
}
