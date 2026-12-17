package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager.IllagerSpell;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Evoker combat pipeline. The vanilla no-flag spell goals keep their timers
 * and effects. Casting owns navigation/look (1), then avoid player/Creaking
 * (2/3), then a bounded approach to spell range. The approach is not a
 * vanilla goal; it only positions through PathNavigation and is cancelled by
 * casting or avoidance.
 */
public final class EvokerCombatDriver implements MechanicsDriver {
    private final SpellCastingDriver cast;
    private final AvoidanceDriver avoid;
    private final EvokerApproachDriver approach;

    public EvokerCombatDriver(Evoker mob, @Nullable IllagerSpell spellAtCapture) {
        this.cast = new SpellCastingDriver(mob, spellAtCapture, () -> IllagerAccess.wololoTarget(mob));
        this.avoid = new AvoidanceDriver(
                mob,
                List.of(
                        AvoidanceDriver.AvoidTarget.of(Player.class, 8.0F, 0.6D, 1.0D),
                        AvoidanceDriver.AvoidTarget.of(Creaking.class, 8.0F, 0.6D, 1.0D)));
        this.approach = new EvokerApproachDriver(mob);
    }

    @Override
    public void start() {
        this.cast.start();
        this.avoid.cancel();
        this.approach.cancel();
    }

    @Override
    public void stop() {
        this.cast.stop();
        this.avoid.cancel();
        this.approach.cancel();
    }

    @Override
    public void tick() {
        this.cast.tick();
        if (this.cast.isCasting()) {
            this.avoid.cancel();
            this.approach.cancel();
            return;
        }

        if (this.avoid.tick()) {
            this.approach.cancel();
            return;
        }

        this.approach.tick();
    }
}
