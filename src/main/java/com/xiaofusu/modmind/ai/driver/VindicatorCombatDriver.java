package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;

import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.illager.Vindicator;

/**
 * Vindicator priority order: avoid Creaking (1), raid door breaking (2) and
 * melee (5). Avoidance cancels the other two. While a door is being broken the
 * melee driver is suspended rather than allowed to consume its cooldown.
 * A raid FLANK role changes only the approach point; attacks and cooldowns
 * remain untouched.
 */
public final class VindicatorCombatDriver implements MechanicsDriver {
    private final Vindicator mob;
    private final AvoidanceDriver avoid;
    private final BreakDoorDriver breakDoor;
    private final MeleeAttackDriver melee;
    private boolean meleeRunning;

    public VindicatorCombatDriver(Vindicator mob) {
        this.mob = mob;
        this.avoid = new AvoidanceDriver(
                mob,
                List.of(AvoidanceDriver.AvoidTarget.of(Creaking.class, 8.0F, 1.0D, 1.2D)));
        this.breakDoor = new BreakDoorDriver(mob);
        this.melee = new MeleeAttackDriver(
                mob,
                1.0D,
                false,
                MeleeAttackDriver.AggressiveStyle.ALWAYS,
                new MeleeAttackDriver.TacticSource() {
                    @Override
                    public MeleeAttackDriver.Tactic tactic() {
                        RaidRoleService.Role role = RaidRoleService.roleOf(VindicatorCombatDriver.this.mob);
                        return role != null && role.kind() == RaidRoleKind.FLANK
                                ? MeleeAttackDriver.Tactic.FLANK
                                : MeleeAttackDriver.Tactic.DIRECT;
                    }

                    @Override
                    public int epoch() {
                        RaidRoleService.Role role = RaidRoleService.roleOf(VindicatorCombatDriver.this.mob);
                        return role == null ? 0 : role.epoch();
                    }
                });
    }

    @Override
    public void start() {
        this.avoid.cancel();
        this.breakDoor.cancel();
        this.meleeRunning = false;
    }

    @Override
    public void stop() {
        this.avoid.cancel();
        this.breakDoor.cancel();
        if (this.meleeRunning) {
            this.melee.stop();
            this.meleeRunning = false;
        }
    }

    @Override
    public void tick() {
        if (this.avoid.tick()) {
            this.breakDoor.cancel();
            if (this.meleeRunning) {
                this.melee.stop();
                this.meleeRunning = false;
                this.avoid.reissueNavigation();
            }

            return;
        }

        if (this.breakDoor.tick()) {
            return;
        }

        if (!this.meleeRunning) {
            this.melee.start();
            this.meleeRunning = true;
        }

        this.melee.tick();
    }
}
