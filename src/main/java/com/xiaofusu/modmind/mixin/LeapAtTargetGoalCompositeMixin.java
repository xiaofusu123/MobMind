package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.LeapAtTargetGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Restores the spider's own mount leap while the skeleton rider is present.
 * The check remains vanilla for every non-composite mob.
 */
@Mixin(LeapAtTargetGoal.class)
public abstract class LeapAtTargetGoalCompositeMixin {
    @Redirect(
            method = "canUse",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;hasControllingPassenger()Z"))
    private boolean mobmind$allowCompositeSpiderLeap(Mob mob) {
        return !CompositeControl.isActiveSpider(mob) && mob.hasControllingPassenger();
    }
}
