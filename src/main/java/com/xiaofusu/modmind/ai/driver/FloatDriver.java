package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Mob;

/**
 * Equivalent of the vanilla FloatGoal (JUMP flag). It only kicks the jump
 * control; the entity's own fluid physics remains in charge.
 */
public final class FloatDriver implements MechanicsDriver {
    private final Mob mob;

    public FloatDriver(Mob mob) {
        this.mob = mob;
    }

    @Override
    public void tick() {
        boolean needsFloat = this.mob.isInWater()
                        && this.mob.getFluidHeight(FluidTags.WATER) > this.mob.getFluidJumpThreshold()
                || this.mob.isInLava()
                || this.mob.isInFluidType(
                        (fluidType, height) -> this.mob.canSwimInFluidType(fluidType)
                                && height > this.mob.getFluidJumpThreshold());

        if (needsFloat && this.mob.getRandom().nextFloat() < 0.8F) {
            this.mob.getJumpControl().jump();
        }
    }
}
