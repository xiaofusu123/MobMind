package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.camel.Camel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a Mob rider owns a Camel Husk caravan, the camel's native Brain must
 * not walk, follow or randomly sit over the rider's navigation. Its passive
 * callbacks (interaction, damage, movement physics, saddle/leash rules) remain
 * untouched. The Brain resumes when the composite state ends.
 */
@Mixin(Camel.class)
public abstract class CamelCompositeMixin {
    @Inject(method = "customServerAiStep", at = @At("HEAD"), cancellable = true)
    private void mobmind$suppressCaravanBrain(ServerLevel level, CallbackInfo callback) {
        if (CompositeControl.isActiveCamel((Camel)(Object)this)) {
            callback.cancel();
        }
    }
}
