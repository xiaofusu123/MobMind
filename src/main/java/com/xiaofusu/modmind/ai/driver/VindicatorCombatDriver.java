package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.illager.Vindicator;

/**
 * Vindicator priority order: avoid Creaking (1) then melee (5). Raid wooden
 * door contexts are not controlled here: the profile releases the Brain so
 * vanilla {@code VindicatorBreakDoorGoal} and {@code RaiderOpenDoorGoal} keep
 * their original priority/flag race. A raid FLANK role changes only the
 * approach point; attacks and cooldowns remain untouched.
 */
public final class VindicatorCombatDriver implements MechanicsDriver {
    private final Vindicator mob;
    private final AvoidanceDriver avoid;
    private final MeleeAttackDriver melee;
    private boolean meleeRunning;

    public VindicatorCombatDriver(Vindicator mob) {
        this.mob = mob;
        this.avoid = new AvoidanceDriver(
                mob,
                List.of(AvoidanceDriver.AvoidTarget.of(Creaking.class, 8.0F, 1.0D, 1.2D)));
        this.melee = new MeleeAttackDriver(
                mob,
                1.0D,
                false,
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
                        RaidRoleService.Role role = RaidRoleService.roleOf(VindicatorCombatDriver.this.mob);
                        if (role == null) {
                            return new MeleeAttackDriver.TacticSnapshot(MeleeAttackDriver.Tactic.DIRECT, 0);
                        }
                        MeleeAttackDriver.Tactic tactic = switch (role.kind()) {
                            case PRESSURE -> MeleeAttackDriver.Tactic.PRESSURE;
                            case FLANK -> MeleeAttackDriver.Tactic.FLANK;
                            default -> MeleeAttackDriver.Tactic.DIRECT;
                        };
                        return new MeleeAttackDriver.TacticSnapshot(tactic, role.epoch());
                    }
                });
    }

    @Override
    public void start() {
        this.avoid.cancel();
        this.meleeRunning = false;
    }

    @Override
    public void stop() {
        this.avoid.cancel();
        if (this.meleeRunning) {
            this.melee.stop();
            this.meleeRunning = false;
        }
    }

    @Override
    public void tick() {
        if (this.avoid.tick()) {
            if (this.meleeRunning) {
                this.melee.stop();
                this.meleeRunning = false;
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
}
