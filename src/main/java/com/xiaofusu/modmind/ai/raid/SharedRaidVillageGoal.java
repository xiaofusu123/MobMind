package com.xiaofusu.modmind.ai.raid;

import java.util.EnumSet;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.raid.Raider;

/**
 * Shared village traversal goal for raiders without an attack target.
 * It only moves to the route chosen by {@link RaidSquadService}; targets and
 * raid state are never written. Priority order is documented in
 * docs/plans/events/raid.md.
 */
public final class SharedRaidVillageGoal extends Goal {
    private final Raider raider;

    public SharedRaidVillageGoal(Raider raider) {
        this.raider = raider;
        this.setFlags(EnumSet.of(Goal.Flag.MOVE));
    }

    @Override
    public boolean canUse() {
        return RaidSquadService.canUseSharedGoal(this.raider);
    }

    @Override
    public boolean canContinueToUse() {
        return RaidSquadService.canContinueSharedGoal(this.raider);
    }

    @Override
    public void start() {
        this.raider.setNoActionTime(0);
        RaidSquadService.onSharedGoalStart(this.raider);
    }

    @Override
    public void stop() {
        RaidSquadService.onSharedGoalStop(this.raider);
    }

    @Override
    public void tick() {
        RaidSquadService.tickSharedGoal(this.raider);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }
}
