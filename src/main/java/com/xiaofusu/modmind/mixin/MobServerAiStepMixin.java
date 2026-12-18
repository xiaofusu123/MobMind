package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;
import com.xiaofusu.modmind.nativeai.NativeBrainManager;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.raid.Raider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Narrow hook that runs after the native Brain and the MoveControl output but
 * before LivingEntity.travel. It is the only place the optional native-Brain
 * movement overlay is allowed to touch velocity.
 */
@Mixin(Mob.class)
public abstract class MobServerAiStepMixin {
    @Inject(method = "serverAiStep", at = @At("TAIL"))
    private void mobmind$afterServerAiStep(CallbackInfo callback) {
        Mob mob = (Mob) (Object) this;
        NativeBrainManager.applyOverlay(mob);
        if (mob instanceof Raider raider) {
            RaidSquadService.observe(raider);
            RaidSquadService.applyBoids(mob);
        }
        if (mobmind$isConstraintManaged(mob)) {
            ContextService.enforceMovementConstraints(mob);
        }
    }

    @Inject(method = "aiStep", at = @At("TAIL"))
    private void mobmind$afterAiStep(CallbackInfo callback) {
        Mob mob = (Mob) (Object) this;
        if (mobmind$isConstraintManaged(mob)) {
            ContextService.enforcePositionConstraints(mob);
        }
    }

    private static boolean mobmind$isConstraintManaged(Mob mob) {
        return ActivationEngine.isActive(mob) || NativeBrainManager.isConstraintManaged(mob);
    }
}
