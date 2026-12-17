package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Ghast;

/**
 * Equivalent of Ghast.GhastLookGoal: every tick use the vanilla
 * faceMovementDirection result. It deliberately does not stare at the target.
 */
public final class GhastLookDriver implements MechanicsDriver {
    private final Ghast ghast;

    public GhastLookDriver(Ghast ghast) {
        this.ghast = ghast;
    }

    @Override
    public void tick() {
        Ghast.faceMovementDirection((Mob) this.ghast);
    }
}
