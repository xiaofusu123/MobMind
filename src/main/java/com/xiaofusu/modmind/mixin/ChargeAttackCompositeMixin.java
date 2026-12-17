package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.ai.behavior.ChargeAttack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The vanilla Zombie Nautilus charge temporarily takes movement ownership.
 * CompositeControl uses these boundaries to absorb the Drowned rider's
 * movement during the charge and return ownership when the charge ends. The
 * charge's target, damage, cooldown, sound and velocity parameters are not
 * modified.
 */
@Mixin(ChargeAttack.class)
public abstract class ChargeAttackCompositeMixin {
    @Inject(method = "start", at = @At("HEAD"))
    private void mobmind$compositeChargeStart(ServerLevel level, Animal owner, long gameTime, CallbackInfo callback) {
        CompositeControl.onChargeStart(owner);
    }

    @Inject(method = "stop", at = @At("HEAD"))
    private void mobmind$compositeChargeStop(ServerLevel level, Animal owner, long gameTime, CallbackInfo callback) {
        CompositeControl.onChargeStop(owner);
    }
}
