package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.world.entity.animal.armadillo.Armadillo;
import net.minecraft.world.entity.monster.spider.Spider;

/**
 * Spider combat pipeline in vanilla goal priority order: avoid Armadillo (2),
 * leap at the target (3), then melee (4). Leap and melee use the MOVE flag in
 * vanilla, so only one of them owns movement at a time; pausing melee here also
 * matches the vanilla goal restart (the attack cooldown starts fresh, never
 * shorter). {@code WallClimberNavigation} stays the path executor.
 */
public final class SpiderCombatDriver implements MechanicsDriver {
    private final Spider spider;
    private final AvoidanceDriver avoid;
    private final SpiderLeapDriver leap;
    private final MeleeAttackDriver melee;
    private boolean meleeRunning;

    public SpiderCombatDriver(Spider spider) {
        this.spider = spider;
        this.avoid = new AvoidanceDriver(
                spider,
                List.of(AvoidanceDriver.AvoidTarget.of(
                        Armadillo.class,
                        6.0F,
                        1.0D,
                        1.2D,
                        entity -> !((Armadillo)entity).isScared())));
        this.leap = new SpiderLeapDriver(spider);
        this.melee = new MeleeAttackDriver(
                spider,
                1.0D,
                true,
                MeleeAttackDriver.AggressiveStyle.ALWAYS);
    }

    @Override
    public void start() {
        this.avoid.cancel();
        this.leap.cancel();
        this.meleeRunning = false;
    }

    @Override
    public void stop() {
        this.avoid.cancel();
        this.leap.cancel();
        if (this.meleeRunning) {
            this.melee.stop();
            this.meleeRunning = false;
        }
    }

    @Override
    public void tick() {
        if (this.avoid.tick()) {
            this.leap.cancel();
            this.stopMelee();
            return;
        }

        if (this.leap.tick()) {
            this.stopMelee();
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
