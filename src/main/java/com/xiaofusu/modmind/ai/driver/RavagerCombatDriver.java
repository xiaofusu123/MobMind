package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.world.entity.monster.Ravager;

/**
 * Wraps the vanilla-equivalent melee driver for the Ravager. Attack animation,
 * stun and roar make the entity immobile; that state is handled by the vanilla
 * entity callbacks, so the driver submits neither movement nor attacks while it
 * lasts. The melee state is paused, not reset, so no cooldown is shortened.
 */
public final class RavagerCombatDriver implements MechanicsDriver {
    private final Ravager mob;
    private final MeleeAttackDriver melee;
    private boolean meleeRunning;

    public RavagerCombatDriver(Ravager mob) {
        this.mob = mob;
        this.melee = new MeleeAttackDriver(
                mob,
                1.0D,
                true,
                MeleeAttackDriver.AggressiveStyle.ALWAYS,
                new MeleeAttackDriver.TacticSource() {
                    @Override
                    public MeleeAttackDriver.Tactic tactic() {
                        return this.snapshot().tactic();
                    }

                    @Override
                    public int epoch() {
                        return this.snapshot().epoch();
                    }

                    @Override
                    public MeleeAttackDriver.TacticSnapshot snapshot() {
                        RaidRoleService.Role role = RaidRoleService.roleOf(RavagerCombatDriver.this.mob);
                        if (role != null && role.kind() == RaidRoleKind.PRESSURE) {
                            return new MeleeAttackDriver.TacticSnapshot(
                                    MeleeAttackDriver.Tactic.PRESSURE,
                                    role.epoch());
                        }
                        return new MeleeAttackDriver.TacticSnapshot(MeleeAttackDriver.Tactic.DIRECT, 0);
                    }
                });
    }

    @Override
    public void stop() {
        if (this.meleeRunning) {
            this.melee.stop();
            this.meleeRunning = false;
        }
    }

    @Override
    public void tick() {
        if (IllagerAccess.isRavagerImmobile(this.mob)) {
            return;
        }

        if (!this.meleeRunning) {
            this.melee.start();
            this.meleeRunning = true;
        }

        this.melee.tick();
    }
}
