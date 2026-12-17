package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.monster.Creeper;

/**
 * Equivalent of the creeper's {@code MeleeAttackGoal(this, 1.0, false)}.
 * {@code Creeper.doHurtTarget} intentionally returns true without dealing
 * damage, so the generic melee state machine only provides the vanilla
 * approach/empty-swing presentation. The explosion remains in the entity.
 */
public final class CreeperMeleeDriver implements MechanicsDriver {
    private final MeleeAttackDriver melee;

    public CreeperMeleeDriver(Creeper creeper) {
        this.melee = new MeleeAttackDriver(
                creeper,
                1.0D,
                false,
                MeleeAttackDriver.AggressiveStyle.ALWAYS);
    }

    @Override
    public void start() {
        this.melee.start();
    }

    @Override
    public void stop() {
        this.melee.stop();
    }

    @Override
    public void tick() {
        this.melee.tick();
    }
}
