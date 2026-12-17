package com.xiaofusu.modmind.ai.driver;

import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.monster.illager.Vindicator;

/**
 * Equivalent of {@code Vindicator.VindicatorBreakDoorGoal}. The vanilla goal
 * carries MOVE, so Flag takeover stops it. This driver keeps its exact
 * conditions: active raid, normal/hard difficulty, the 1/5 check using
 * {@code reducedTickDelay(10)}, and {@code max(240, 6)} break time. The break
 * progress, sounds, block update events and removal are executed by a real
 * vanilla {@link BreakDoorGoal} instance.
 */
public final class BreakDoorDriver {
    private static final int REDUCED_DOOR_CHECK_INTERVAL = Mth.positiveCeilDiv(10, 2);

    private final Vindicator mob;
    private final BreakDoorGoal vanillaGoal;
    private boolean running;

    public BreakDoorDriver(Vindicator mob) {
        this.mob = mob;
        this.vanillaGoal = new BreakDoorGoal(
                mob,
                6,
                difficulty -> difficulty == Difficulty.NORMAL || difficulty == Difficulty.HARD);
    }

    public void stop() {
        this.cancel();
    }

    /**
     * @return true while the raid door is being broken this tick
     */
    public boolean tick() {
        if (!this.mob.hasActiveRaid()) {
            this.cancel();
            return false;
        }

        boolean fullTick = AiTickClock.isFullAiTick(this.mob);
        if (this.running) {
            if (fullTick && !this.vanillaGoal.canContinueToUse()) {
                this.cancel();
            } else {
                this.vanillaGoal.tick();
                return true;
            }
        }

        if (!fullTick
                || this.mob.getRandom().nextInt(REDUCED_DOOR_CHECK_INTERVAL) != 0
                || !this.vanillaGoal.canUse()) {
            return false;
        }

        this.vanillaGoal.start();
        this.mob.setNoActionTime(0);
        this.running = true;
        this.vanillaGoal.tick();
        return true;
    }

    public void cancel() {
        if (this.running) {
            this.vanillaGoal.stop();
            this.running = false;
        }
    }
}
