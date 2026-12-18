package com.xiaofusu.modmind.ai.path;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** Immutable 16x16x16 block-state snapshot of one chunk section. */
final class SectionSnapshot {
    static final SectionSnapshot AIR = new SectionSnapshot(null, Long.MAX_VALUE);

    private final BlockState @Nullable [] states;
    private final long createdAtGameTime;

    SectionSnapshot(BlockState @Nullable [] states, long createdAtGameTime) {
        this.states = states;
        this.createdAtGameTime = createdAtGameTime;
    }

    BlockState get(int x, int y, int z) {
        if (this.states == null) {
            return Blocks.AIR.defaultBlockState();
        }

        return this.states[(y << 8) | (z << 4) | x];
    }

    long createdAtGameTime() {
        return this.createdAtGameTime;
    }
}
