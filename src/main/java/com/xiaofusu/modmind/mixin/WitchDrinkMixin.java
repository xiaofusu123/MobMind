package com.xiaofusu.modmind.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.xiaofusu.modmind.ai.driver.WitchDrinkDriver;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Witch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Narrow hook for the Witch's self-drink random rolls. Vanilla aiStep keeps
 * owning the drinking/consumption flow; only the four decision rolls are
 * redirected while the Brain is active, giving the documented deterministic
 * priority without duplicating potion timing.
 */
@Mixin(Witch.class)
public abstract class WitchDrinkMixin {
    @Redirect(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 0))
    private float mobmind$waterBreathingRoll(RandomSource random) {
        return WitchDrinkDriver.overrideRandom((Witch)(Object)this, random);
    }

    @Redirect(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 1))
    private float mobmind$fireResistanceRoll(RandomSource random) {
        return WitchDrinkDriver.overrideRandom((Witch)(Object)this, random);
    }

    @Redirect(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 2))
    private float mobmind$healingRoll(RandomSource random) {
        return WitchDrinkDriver.overrideRandom((Witch)(Object)this, random);
    }

    @Redirect(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/RandomSource;nextFloat()F",
                    ordinal = 3))
    private float mobmind$swiftnessRoll(RandomSource random) {
        return WitchDrinkDriver.swiftnessOverrideRandom((Witch)(Object)this, random);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/monster/Witch;getTarget()Lnet/minecraft/world/entity/LivingEntity;",
                    ordinal = 0))
    private LivingEntity mobmind$swiftnessTargetPresent(LivingEntity original) {
        return WitchDrinkDriver.swiftnessTarget((Witch)(Object)this, original);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/monster/Witch;getTarget()Lnet/minecraft/world/entity/LivingEntity;",
                    ordinal = 1))
    private LivingEntity mobmind$swiftnessTargetDistance(LivingEntity original) {
        return WitchDrinkDriver.swiftnessTarget((Witch)(Object)this, original);
    }

    @ModifyExpressionValue(
            method = "aiStep",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/LivingEntity;distanceToSqr(Lnet/minecraft/world/entity/Entity;)D",
                    ordinal = 0))
    private double mobmind$swiftnessDistance(double original) {
        return WitchDrinkDriver.swiftnessDistanceSq((Witch)(Object)this, original);
    }
}
