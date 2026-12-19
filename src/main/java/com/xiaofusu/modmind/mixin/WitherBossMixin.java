package com.xiaofusu.modmind.mixin;

import java.util.List;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.xiaofusu.modmind.boss.BossEnhancement;
import com.xiaofusu.modmind.boss.WitherChoreographer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Narrow D-31 hooks for WitherBoss. Vanilla keeps all goals, flags, timers,
 * sync fields, invulnerability, block breaking, healing and skull creation.
 */
@Mixin(WitherBoss.class)
public abstract class WitherBossMixin {
    @Shadow
    @Final
    private int[] nextHeadUpdate;

    @Shadow
    private int destroyBlocksTick;

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void mobmind$beforeWitherAiStep(CallbackInfo callback) {
        WitherBoss wither = (WitherBoss) (Object) this;
        BossEnhancement.ensureApplied(wither);
        WitherChoreographer.prepareBreakAim(wither, this.destroyBlocksTick, wither.getInvulnerableTicks());
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getX()D",
                    ordinal = 0))
    private double mobmind$breakAimTargetX(double original) {
        return WitherChoreographer.adjustX((WitherBoss) (Object) this, original);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getY()D",
                    ordinal = 0))
    private double mobmind$breakAimTargetYFirst(double original) {
        return WitherChoreographer.adjustY((WitherBoss) (Object) this, original);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getY()D",
                    ordinal = 1))
    private double mobmind$breakAimTargetYSecond(double original) {
        return WitherChoreographer.adjustY((WitherBoss) (Object) this, original);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Entity;getZ()D",
                    ordinal = 0))
    private double mobmind$breakAimTargetZ(double original) {
        return WitherChoreographer.adjustZ((WitherBoss) (Object) this, original);
    }

    @Inject(method = "customServerAiStep", at = @At("HEAD"))
    private void mobmind$beforeWitherCustomAi(ServerLevel level, CallbackInfo callback) {
        WitherBoss wither = (WitherBoss) (Object) this;
        WitherChoreographer.onServerAiStart(wither, wither.tickCount, wither.getInvulnerableTicks());
    }

    @ModifyExpressionValue(
            method = "customServerAiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;getNearbyEntities(Ljava/lang/Class;Lnet/minecraft/world/entity/ai/targeting/TargetingConditions;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<LivingEntity> mobmind$sideHeadSpread(
            List<LivingEntity> original,
            @Local(ordinal = 0) int sideHead) {
        return WitherChoreographer.filterSideCandidates(
                (WitherBoss) (Object) this, sideHead, original);
    }

    @Inject(
            method = "performRangedAttack(ILnet/minecraft/world/entity/LivingEntity;)V",
            at = @At("HEAD"))
    private void mobmind$beforeHeadAttack(int head, LivingEntity target, CallbackInfo callback) {
        WitherBoss wither = (WitherBoss) (Object) this;
        if (head == 0) {
            WitherChoreographer.onMainHeadFired(
                    wither,
                    target,
                    wither.tickCount,
                    wither.getInvulnerableTicks(),
                    this.nextHeadUpdate[0],
                    this.nextHeadUpdate[1]);
        } else if (head >= 2) {
            WitherChoreographer.onSideHeadFired(wither, head - 2);
        }
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void mobmind$afterWitherHurt(
            ServerLevel level,
            net.minecraft.world.damagesource.DamageSource source,
            float amount,
            CallbackInfoReturnable<Boolean> callback) {
        if (Boolean.TRUE.equals(callback.getReturnValue())) {
            WitherChoreographer.onSuccessfulHurt((WitherBoss) (Object) this);
        }
    }

    @Inject(method = "customServerAiStep", at = @At("TAIL"))
    private void mobmind$afterWitherCustomAi(ServerLevel level, CallbackInfo callback) {
        WitherBoss wither = (WitherBoss) (Object) this;
        WitherChoreographer.onServerAiEnd(wither, wither.tickCount, wither.getInvulnerableTicks());
    }
}
