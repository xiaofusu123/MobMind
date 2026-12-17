package com.xiaofusu.modmind.ai;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;

/**
 * Replaces the mob's MoveControl field while Brain overlays are installed.
 * Every control request is forwarded to the original MoveControl; after its
 * tick the Brain overlays may add a bounded horizontal contribution.
 */
final class OverlayMoveControl extends MoveControl {
    private final MoveControl delegate;
    private final BrainAgent agent;

    OverlayMoveControl(Mob mob, MoveControl delegate, BrainAgent agent) {
        super(mob);
        this.delegate = delegate;
        this.agent = agent;
    }

    @Override
    public void tick() {
        this.delegate.tick();
        this.agent.applyMovementOverlays();
    }

    @Override
    public boolean hasWanted() {
        return this.delegate.hasWanted();
    }

    @Override
    public double getSpeedModifier() {
        return this.delegate.getSpeedModifier();
    }

    @Override
    public void setWantedPosition(double x, double y, double z, double speed) {
        this.delegate.setWantedPosition(x, y, z, speed);
    }

    @Override
    public void strafe(float forward, float strafe) {
        this.delegate.strafe(forward, strafe);
    }

    @Override
    public double getWantedX() {
        return this.delegate.getWantedX();
    }

    @Override
    public double getWantedY() {
        return this.delegate.getWantedY();
    }

    @Override
    public double getWantedZ() {
        return this.delegate.getWantedZ();
    }

    @Override
    public void setWait() {
        this.delegate.setWait();
    }
}
