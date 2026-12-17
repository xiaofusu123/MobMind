package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A non-owning rider must still run its vanilla attack/cast/load Goals, but
 * those Goals call getNavigation()/getMoveControl() for movement. Returning
 * the rider's own controls absorbs only that movement output while leaving
 * look, item use and attack logic intact. Non-absorbed mobs keep vanilla
 * delegation to the controlled vehicle.
 */
@Mixin(Mob.class)
public abstract class MobCompositeControlMixin {
    @Shadow
    protected PathNavigation navigation;

    @Shadow
    public MoveControl moveControl;

    @Inject(method = "getNavigation", at = @At("HEAD"), cancellable = true)
    private void mobmind$absorbNavigation(CallbackInfoReturnable<PathNavigation> callback) {
        if (CompositeControl.absorbsMovement((Mob)(Object)this)) {
            callback.setReturnValue(this.navigation);
        }
    }

    @Inject(method = "getMoveControl", at = @At("HEAD"), cancellable = true)
    private void mobmind$absorbMoveControl(CallbackInfoReturnable<MoveControl> callback) {
        if (CompositeControl.absorbsMovement((Mob)(Object)this)) {
            callback.setReturnValue(this.moveControl);
        }
    }
}
