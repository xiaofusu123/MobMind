package com.xiaofusu.modmind.mixin;

import java.util.Optional;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Narrow native-Brain hooks for the Zombie Nautilus rider fix.
 *
 * <p>The ATTACK_TARGET read view comes from the rider's existing target while
 * the composite state is active. Nothing is written to ATTACK_TARGET or
 * ANGRY_AT. All other Brain memories, sensors, activities and the ChargeAttack
 * itself stay vanilla. Non-charge behaviors are skipped while the composite
 * state is active so the native Brain cannot walk or pick its own target.</p>
 */
@Mixin(Brain.class)
@SuppressWarnings({"rawtypes", "unchecked"})
public abstract class BrainCompositeMixin {
    @Inject(method = "getMemory", at = @At("HEAD"), cancellable = true)
    private void mobmind$readNautilusRiderTarget(MemoryModuleType<?> type, CallbackInfoReturnable<Optional<?>> callback) {
        Brain<?> brain = (Brain<?>)(Object)this;
        if (CompositeControl.isNautilusTargetMemory(brain, type)) {
            callback.setReturnValue(Optional.ofNullable(CompositeControl.riderTargetForBrain(brain)));
        }
    }

    @Inject(method = "checkMemory", at = @At("HEAD"), cancellable = true)
    private void mobmind$checkNautilusRiderTarget(
            MemoryModuleType<?> type,
            MemoryStatus status,
            CallbackInfoReturnable<Boolean> callback) {
        Brain<?> brain = (Brain<?>)(Object)this;
        if (!CompositeControl.isNautilusTargetMemory(brain, type)) {
            return;
        }

        boolean present = CompositeControl.riderTargetForBrain(brain) != null;
        boolean result = switch (status) {
            case REGISTERED -> true;
            case VALUE_PRESENT -> present;
            case VALUE_ABSENT -> !present;
        };
        callback.setReturnValue(result);
    }

    @Inject(method = "eraseMemory", at = @At("HEAD"), cancellable = true)
    private void mobmind$preserveNautilusOwnTargetMemory(MemoryModuleType<?> type, CallbackInfo callback) {
        if (CompositeControl.isNautilusTargetMemory((Brain<?>)(Object)this, type)) {
            callback.cancel();
        }
    }

    @Redirect(
            method = "startEachNonRunningBehavior",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;tryStart(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)Z"))
    private boolean mobmind$skipNautilusNonChargeStart(
            BehaviorControl behavior,
            ServerLevel level,
            LivingEntity owner,
            long gameTime) {
        if (CompositeControl.suppressesNautilusBehavior(owner, behavior)) {
            return false;
        }
        return behavior.tryStart(level, owner, gameTime);
    }

    @Redirect(
            method = "tickEachRunningBehavior",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;tickOrStop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/LivingEntity;J)V"))
    private void mobmind$stopNautilusNonChargeBehavior(
            BehaviorControl behavior,
            ServerLevel level,
            LivingEntity owner,
            long gameTime) {
        if (CompositeControl.suppressesNautilusBehavior(owner, behavior)) {
            behavior.doStop(level, owner, gameTime);
            return;
        }
        behavior.tickOrStop(level, owner, gameTime);
    }
}
