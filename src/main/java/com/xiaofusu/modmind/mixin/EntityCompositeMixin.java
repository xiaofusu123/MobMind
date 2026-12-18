package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Narrow composite hook for the Ravager mount. The raider-ridden Ravager owns
 * movement, so its own RandomStrollGoal and PathfindToRaidGoal must not be
 * blocked by their generic {@code hasControllingPassenger()} guards. This only
 * applies to an active, still-mounted RAVAGER_RIDER composite; all other
 * entities and combinations keep the vanilla answer.
 */
@Mixin(Entity.class)
public abstract class EntityCompositeMixin {
    @Inject(method = "hasControllingPassenger", at = @At("HEAD"), cancellable = true)
    private void mobmind$hideRavagerMountPassenger(CallbackInfoReturnable<Boolean> callback) {
        Entity self = (Entity)(Object)this;
        if (self instanceof Mob mob && CompositeControl.hidesControllingPassengerForMount(mob)) {
            callback.setReturnValue(false);
        }
    }
}
