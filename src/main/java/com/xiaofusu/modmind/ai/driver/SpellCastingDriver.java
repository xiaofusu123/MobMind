package com.xiaofusu.modmind.ai.driver;

import java.util.function.Supplier;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager.IllagerSpell;
import org.jspecify.annotations.Nullable;

/**
 * Restores the visual/positional half of the disabled vanilla
 * {@code SpellcasterCastingSpellGoal}: stop navigation, look at the target
 * (or the evoker's wololo sheep), sync the spell id again after the old goal's
 * {@code stop()} cleared it, and clear it when the casting pose ends. The
 * vanilla no-flag use-spell goals remain solely responsible for timers and
 * spell effects.
 */
public final class SpellCastingDriver implements MechanicsDriver {
    private final SpellcasterIllager mob;
    private final @Nullable IllagerSpell spellAtCapture;
    private final Supplier<@Nullable Entity> fallbackLookTarget;
    private boolean wasCasting;

    public SpellCastingDriver(
            SpellcasterIllager mob,
            @Nullable IllagerSpell spellAtCapture,
            Supplier<@Nullable Entity> fallbackLookTarget) {
        this.mob = mob;
        this.spellAtCapture = spellAtCapture;
        this.fallbackLookTarget = fallbackLookTarget;
    }

    @Override
    public void start() {
        this.wasCasting = IllagerAccess.spellCastingTicks(this.mob) > 0;
        if (this.wasCasting) {
            IllagerSpell spell = this.spellAtCapture;
            if (spell == null) {
                spell = IllagerAccess.currentSpell(this.mob);
            }

            if (spell != IllagerSpell.NONE) {
                this.mob.setIsCastingSpell(spell);
            }

            this.mob.getNavigation().stop();
        }
    }

    @Override
    public void tick() {
        if (IllagerAccess.spellCastingTicks(this.mob) > 0) {
            this.wasCasting = true;
            this.mob.getNavigation().stop();
            Entity target = this.mob.getTarget();
            if (target == null) {
                target = this.fallbackLookTarget.get();
            }

            if (target != null) {
                this.mob.getLookControl().setLookAt(
                        target,
                        this.mob.getMaxHeadYRot(),
                        this.mob.getMaxHeadXRot());
            }

            return;
        }

        if (this.wasCasting && AiTickClock.isFullAiTick(this.mob)) {
            this.mob.setIsCastingSpell(IllagerSpell.NONE);
            this.wasCasting = false;
        }
    }

    @Override
    public void stop() {
        this.wasCasting = false;
    }

    public boolean isCasting() {
        // Keep the casting lock until the full tick on which the vanilla
        // CastingSpellGoal would have stopped, not on the half tick that
        // decremented the counter to zero.
        return IllagerAccess.spellCastingTicks(this.mob) > 0 || this.wasCasting;
    }
}
