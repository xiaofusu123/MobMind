package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.nativeai.NativeBrainManager;

import net.minecraft.world.entity.Mob;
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
        NativeBrainManager.applyOverlay((Mob) (Object) this);
    }
}
