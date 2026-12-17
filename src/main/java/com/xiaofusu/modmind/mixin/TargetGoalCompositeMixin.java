package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * TargetGoal.canReach() is a target-selection read, not a movement output.
 * For an absorbed rider it must still probe reachability from the mount, as
 * vanilla does, instead of from the rider's own (passenger) position.
 */
@Mixin(TargetGoal.class)
public abstract class TargetGoalCompositeMixin {
    @Redirect(
            method = "canReach",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Mob;getNavigation()Lnet/minecraft/world/entity/ai/navigation/PathNavigation;"))
    private PathNavigation mobmind$compositeTargetReachNavigation(Mob mob) {
        return CompositeControl.targetReachNavigation(mob);
    }
}
