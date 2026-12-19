package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.boss.DragonChoreographer;

import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhaseManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Narrow phase-boundary notification; never alters vanilla phase transitions. */
@Mixin(EnderDragonPhaseManager.class)
public abstract class EnderDragonPhaseManagerMixin {
    @Shadow
    @Final
    private EnderDragon dragon;

    @Shadow
    private DragonPhaseInstance currentPhase;

    @Inject(method = "setPhase", at = @At("TAIL"))
    private void mobmind$afterSetPhase(EnderDragonPhase<?> phase, CallbackInfo callback) {
        if (this.currentPhase != null) {
            DragonChoreographer.onPhaseActive(this.dragon, this.currentPhase.getPhase());
        }
    }
}
