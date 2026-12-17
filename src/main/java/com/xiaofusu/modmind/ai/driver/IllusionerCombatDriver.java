package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.illager.Illusioner;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager.IllagerSpell;
import org.jspecify.annotations.Nullable;

/**
 * Illusioner priority order: casting (1) preempts Creaking avoidance (3),
 * which preempts the bow (6). Casting and avoidance stop the bow and restart
 * a complete bow cycle afterwards.
 */
public final class IllusionerCombatDriver implements MechanicsDriver {
    private final SpellCastingDriver cast;
    private final AvoidanceDriver avoid;
    private final IllusionerBowDriver bow;
    private boolean bowRunning;

    public IllusionerCombatDriver(Illusioner mob, @Nullable IllagerSpell spellAtCapture) {
        this.cast = new SpellCastingDriver(mob, spellAtCapture, () -> null);
        this.avoid = new AvoidanceDriver(
                mob,
                List.of(AvoidanceDriver.AvoidTarget.of(Creaking.class, 8.0F, 1.0D, 1.2D)));
        this.bow = new IllusionerBowDriver(mob);
    }

    @Override
    public void start() {
        this.cast.start();
        this.avoid.cancel();
        this.bowRunning = false;
    }

    @Override
    public void stop() {
        this.cast.stop();
        this.avoid.cancel();
        if (this.bowRunning) {
            this.bow.stop();
            this.bowRunning = false;
        }
    }

    @Override
    public void tick() {
        this.cast.tick();
        if (this.cast.isCasting()) {
            this.avoid.cancel();
            this.stopBow();
            return;
        }

        if (this.avoid.tick()) {
            this.stopBow();
            return;
        }

        if (!this.bowRunning) {
            this.bow.start();
            this.bowRunning = true;
        }

        this.bow.tick();
    }

    private void stopBow() {
        if (this.bowRunning) {
            this.bow.stop();
            this.bowRunning = false;
        }
    }
}
