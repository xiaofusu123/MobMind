package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.animal.feline.Ocelot;
import net.minecraft.world.entity.monster.Creeper;

/**
 * Creeper combat pipeline. {@code SwellGoal} (MOVE, priority 2) outranks the
 * cat/ocelot avoidance (MOVE, priority 3), which in turn outranks the
 * creeper's {@code MeleeAttackGoal} (MOVE/LOOK, priority 4). While the swell
 * rule is active the avoidance and melee drivers are stopped and do not move
 * the creeper. Once it stops, the lower-priority state machines restart like
 * the vanilla goals would. Neither the swell value nor the swell direction is
 * reset on takeover or release.
 */
public final class CreeperCombatDriver implements MechanicsDriver {
    private final CreeperSwellDriver swell;
    private final AvoidanceDriver avoid;
    private final CreeperMeleeDriver melee;
    private boolean meleeRunning;

    public CreeperCombatDriver(Creeper creeper) {
        this.swell = new CreeperSwellDriver(creeper);
        this.avoid = new AvoidanceDriver(
                creeper,
                List.of(
                        AvoidanceDriver.AvoidTarget.of(Ocelot.class, 6.0F, 1.0D, 1.2D),
                        AvoidanceDriver.AvoidTarget.of(Cat.class, 6.0F, 1.0D, 1.2D)));
        this.melee = new CreeperMeleeDriver(creeper);
    }

    @Override
    public void start() {
        this.swell.reset();
        this.avoid.cancel();
        this.meleeRunning = false;
    }

    @Override
    public void stop() {
        this.swell.reset();
        this.avoid.cancel();
        this.stopMelee();
    }

    @Override
    public void tick() {
        if (this.swell.tick()) {
            this.avoid.cancel();
            this.stopMelee();
            return;
        }

        if (this.avoid.tick()) {
            if (this.meleeRunning) {
                this.stopMelee();
                this.avoid.reissueNavigation();
            }
            return;
        }

        if (!this.meleeRunning) {
            this.melee.start();
            this.meleeRunning = true;
        }

        this.melee.tick();
    }

    private void stopMelee() {
        if (this.meleeRunning) {
            this.melee.stop();
            this.meleeRunning = false;
        }
    }
}
