package com.xiaofusu.modmind.ai;

import net.minecraft.world.entity.ai.goal.Goal;

/**
 * No-flag host Goal. It is appended to the GoalSelector and reports
 * requiresUpdateEveryTick so that it also ticks on half AI ticks.
 */
final class BrainHostGoal extends Goal {
    private final BrainAgent agent;

    BrainHostGoal(BrainAgent agent) {
        this.agent = agent;
    }

    @Override
    public boolean canUse() {
        return this.agent.active;
    }

    @Override
    public boolean canContinueToUse() {
        return this.agent.active && !this.agent.mob.isRemoved();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        this.agent.onHostStart();
    }

    @Override
    public void tick() {
        this.agent.tick();
    }

    @Override
    public void stop() {
        this.agent.onHostStop();
    }
}
