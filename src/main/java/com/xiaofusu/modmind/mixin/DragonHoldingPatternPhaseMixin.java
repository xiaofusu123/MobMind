package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.boss.DragonChoreographer;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonHoldingPatternPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * D-30: after a completed holding path, let vanilla perform its landing and
 * strafe decisions first. Only when the dragon stays in HOLDING does the
 * choreographer offer the next non-forced air recipe (B/C/D). Recipe A still
 * requires the vanilla strafe opportunity.
 */
@Mixin(DragonHoldingPatternPhase.class)
public abstract class DragonHoldingPatternPhaseMixin {
    @Shadow
    private Path currentPath;

    @Unique
    private boolean mobmind$pathWasDone;

    private EnderDragon mobmind$dragon() {
        return ((AbstractDragonPhaseInstance) (Object) this).dragon;
    }

    @Inject(method = "findNewTarget", at = @At("HEAD"))
    private void mobmind$rememberPathDone(ServerLevel level, CallbackInfo callback) {
        this.mobmind$pathWasDone = this.currentPath != null && this.currentPath.isDone();
    }

    @Inject(method = "findNewTarget", at = @At("TAIL"))
    private void mobmind$afterHoldingDecision(ServerLevel level, CallbackInfo callback) {
        if (this.mobmind$pathWasDone) {
            EnderDragon dragon = mobmind$dragon();
            if (dragon.getPhaseManager().getCurrentPhase().getPhase()
                    == EnderDragonPhase.HOLDING_PATTERN) {
                DragonChoreographer.onHoldingOpportunity(dragon, dragon.tickCount);
            }
        }
        this.mobmind$pathWasDone = false;
    }
}
