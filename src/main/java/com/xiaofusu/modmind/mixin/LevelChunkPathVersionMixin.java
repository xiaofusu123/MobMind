package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.ai.path.ChunkVersions;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Narrow pure-counter hook for Layered snapshot invalidation. It never alters
 * the block write result and only reacts when the vanilla write succeeded.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkPathVersionMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void mobmind$countPathWrite(
            BlockPos pos,
            BlockState state,
            int flags,
            CallbackInfoReturnable<BlockState> callback) {
        if (callback.getReturnValue() == null) {
            return;
        }

        LevelChunk self = (LevelChunk)(Object) this;
        if (self.getLevel() instanceof ServerLevel level) {
            ChunkVersions.onBlockChanged(level, self.getPos());
        }
    }
}
