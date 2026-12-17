package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.Monster;
import org.jspecify.annotations.Nullable;

/**
 * Reconciles the vanilla SpearUseGoal (priority 2) and ZombieAttackGoal
 * (priority 3) for a Zombie-family mob. Both goals carry MOVE/LOOK in vanilla,
 * so only one can run; the main-hand kinetic weapon decides which one this
 * coordinator delegates to.
 */
public final class ZombieCombatDriver implements MechanicsDriver {
    private final Monster mob;
    private final SpearUseDriver spear;
    private final MeleeAttackDriver melee;
    private @Nullable MechanicsDriver current;

    public ZombieCombatDriver(Monster mob, double meleeSpeedModifier) {
        this.mob = mob;
        this.spear = new SpearUseDriver(mob, 1.0D, 1.0D, 10.0F, 2.0F);
        this.melee = new MeleeAttackDriver(
                (PathfinderMob) mob,
                meleeSpeedModifier,
                false,
                MeleeAttackDriver.AggressiveStyle.ZOMBIE_ARM);
    }

    @Override
    public void start() {
        this.current = null;
    }

    @Override
    public void stop() {
        if (this.current != null) {
            this.current.stop();
            this.current = null;
        }
    }

    @Override
    public void tick() {
        if (this.current == null || AiTickClock.isFullAiTick(this.mob)) {
            MechanicsDriver desired = this.mob.getMainHandItem().has(DataComponents.KINETIC_WEAPON)
                    ? this.spear
                    : this.melee;
            if (desired != this.current) {
                if (this.current != null) {
                    this.current.stop();
                }

                this.current = desired;
                this.current.start();
            }
        }

        if (this.current != null) {
            this.current.tick();
        }
    }
}
