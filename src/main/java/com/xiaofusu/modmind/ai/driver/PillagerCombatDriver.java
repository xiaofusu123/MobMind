package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.illager.Pillager;

/**
 * Pillager priority order with the vanilla MOVE owners: avoid Creaking (1)
 * preempts the crossbow attack (3). Avoidance cancels loading and restarts a
 * complete crossbow cycle when the flight ends.
 */
public final class PillagerCombatDriver implements MechanicsDriver {
    private final Pillager mob;
    private final AvoidanceDriver avoid;
    private final CrossbowAttackDriver crossbow;
    private boolean crossbowRunning;

    public PillagerCombatDriver(Pillager mob) {
        this.mob = mob;
        this.avoid = new AvoidanceDriver(
                mob,
                List.of(AvoidanceDriver.AvoidTarget.of(Creaking.class, 8.0F, 1.0D, 1.2D)));
        this.crossbow = new CrossbowAttackDriver(mob);
    }

    @Override
    public void start() {
        this.avoid.cancel();
        this.crossbowRunning = false;
    }

    @Override
    public void stop() {
        this.avoid.cancel();
        if (this.crossbowRunning) {
            this.crossbow.stop();
            this.crossbowRunning = false;
        }
    }

    @Override
    public void tick() {
        if (this.avoid.tick()) {
            if (this.crossbowRunning) {
                this.crossbow.stop();
                this.crossbowRunning = false;
                this.avoid.reissueNavigation();
            }

            return;
        }

        if (!this.crossbowRunning) {
            this.crossbow.start();
            this.crossbowRunning = true;
        }

        this.crossbow.tick();
    }
}
