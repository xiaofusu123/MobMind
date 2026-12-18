package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.ai.context.TrialSpawnerContextProvider;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Narrow block-entity lifecycle hook for the read-only trial-spawner index.
 * Only TrialSpawnerBlockEntity instances are registered; every other block
 * entity returns immediately. The hook never reads or writes gameplay state.
 */
@Mixin(BlockEntity.class)
public abstract class BlockEntityTrialSpawnerMixin {
    @Inject(method = "setLevel", at = @At("TAIL"))
    private void mobmind$registerTrialSpawner(Level level, CallbackInfo callback) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (!(self instanceof TrialSpawnerBlockEntity spawner)) {
            return;
        }

        if (level instanceof ServerLevel serverLevel) {
            TrialSpawnerContextProvider.register(serverLevel, spawner);
        } else {
            TrialSpawnerContextProvider.unregister(spawner);
        }
    }

    @Inject(method = "setRemoved", at = @At("TAIL"))
    private void mobmind$unregisterTrialSpawner(CallbackInfo callback) {
        BlockEntity self = (BlockEntity) (Object) this;
        if (self instanceof TrialSpawnerBlockEntity spawner) {
            TrialSpawnerContextProvider.unregister(spawner);
        }
    }
}
