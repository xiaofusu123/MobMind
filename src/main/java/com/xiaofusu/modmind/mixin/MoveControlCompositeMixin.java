package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.core.Holder;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.control.MoveControl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Uses the controlling rider's MOVEMENT_SPEED only for the chicken jockey's
 * vanilla MoveControl. The attribute instances themselves are never changed.
 */
@Mixin(MoveControl.class)
public abstract class MoveControlCompositeMixin {
    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Mob;getAttributeValue(Lnet/minecraft/core/Holder;)D",
                    ordinal = 0))
    private double mobmind$chickenJockeySpeed0(Mob mob, Holder<Attribute> attribute) {
        return CompositeControl.effectiveMovementSpeed(mob, attribute);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Mob;getAttributeValue(Lnet/minecraft/core/Holder;)D",
                    ordinal = 1))
    private double mobmind$chickenJockeySpeed1(Mob mob, Holder<Attribute> attribute) {
        return CompositeControl.effectiveMovementSpeed(mob, attribute);
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/Mob;getAttributeValue(Lnet/minecraft/core/Holder;)D",
                    ordinal = 2))
    private double mobmind$chickenJockeySpeed2(Mob mob, Holder<Attribute> attribute) {
        return CompositeControl.effectiveMovementSpeed(mob, attribute);
    }
}
