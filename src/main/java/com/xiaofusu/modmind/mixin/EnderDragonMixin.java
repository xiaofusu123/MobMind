package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.boss.BossEnhancement;
import com.xiaofusu.modmind.boss.DragonChoreographer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** D-30/D-32 narrow hooks for EnderDragon. */
@Mixin(EnderDragon.class)
public abstract class EnderDragonMixin {
    @Inject(method = "aiStep", at = @At("HEAD"))
    private void mobmind$beforeDragonAiStep(CallbackInfo callback) {
        EnderDragon dragon = (EnderDragon) (Object) this;
        BossEnhancement.ensureApplied(dragon);
        DragonChoreographer.onDragonTickStart(dragon);
    }

    @Inject(
            method = "hurt(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/boss/enderdragon/EnderDragonPart;Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("RETURN"))
    private void mobmind$afterDragonHurt(
            ServerLevel level,
            EnderDragonPart part,
            DamageSource source,
            float amount,
            CallbackInfoReturnable<Boolean> callback) {
        if (Boolean.TRUE.equals(callback.getReturnValue())) {
            DragonChoreographer.onDragonHurt((EnderDragon) (Object) this, source);
        }
    }
}
