package com.xiaofusu.modmind.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.xiaofusu.modmind.boss.DragonChoreographer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhaseManager;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * D-30 strafe hooks. The vanilla phase keeps its id, charge counter, range,
 * angle, line-of-sight check and DragonFireball creation; only the target,
 * the post-shot transition and the fly target are coordinated.
 */
@Mixin(DragonStrafePlayerPhase.class)
public abstract class DragonStrafePlayerPhaseMixin {
    @Shadow
    private LivingEntity attackTarget;

    private EnderDragon mobmind$dragon() {
        return ((AbstractDragonPhaseInstance) (Object) this).dragon;
    }

    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private LivingEntity mobmind$preferredMainTarget(LivingEntity original) {
        return DragonChoreographer.preferredMainTarget(mobmind$dragon(), original);
    }

    @Inject(method = "setTarget", at = @At("RETURN"))
    private void mobmind$afterSetTarget(LivingEntity target, CallbackInfo callback) {
        EnderDragon dragon = mobmind$dragon();
        DragonChoreographer.onStrafeTargetSet(dragon, this.attackTarget, dragon.tickCount);
    }

    @Inject(method = "doServerTick", at = @At("HEAD"), cancellable = true)
    private void mobmind$beforeStrafeTick(ServerLevel level, CallbackInfo callback) {
        EnderDragon dragon = mobmind$dragon();
        if (DragonChoreographer.shouldHandleStrafeTick(
                dragon, level, this.attackTarget, dragon.tickCount)) {
            callback.cancel();
        }
    }

    @WrapOperation(
            method = "doServerTick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/boss/enderdragon/phases/EnderDragonPhaseManager;setPhase(Lnet/minecraft/world/entity/boss/enderdragon/phases/EnderDragonPhase;)V",
                    ordinal = 1))
    private void mobmind$afterStrafeFire(
            EnderDragonPhaseManager manager,
            EnderDragonPhase<?> phase,
            Operation<Void> original) {
        EnderDragon dragon = mobmind$dragon();
        boolean callOriginal = DragonChoreographer.handleStrafeFire(
                dragon,
                (DragonStrafePlayerPhase) (Object) this,
                this.attackTarget,
                manager,
                dragon.tickCount);
        if (callOriginal) {
            original.call(manager, phase);
        }
    }

    @Inject(method = "getFlyTargetLocation", at = @At("RETURN"), cancellable = true)
    private void mobmind$flyTargetOverride(CallbackInfoReturnable<Vec3> callback) {
        Vec3 override = DragonChoreographer.flyTargetOverride(mobmind$dragon());
        if (override != null) {
            callback.setReturnValue(override);
        }
    }
}
