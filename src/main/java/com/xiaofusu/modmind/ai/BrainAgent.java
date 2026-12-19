package com.xiaofusu.modmind.ai;

import java.util.EnumSet;
import java.util.List;

import com.xiaofusu.modmind.MobMind;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/**
 * Per-entity TacticalBrain state. It records exactly what the takeover is
 * allowed to preserve and restore.
 */
final class BrainAgent {
    final Mob mob;
    final MobProfile profile;
    final List<MechanicsDriver> drivers;
    final List<MovementOverlay> overlays;
    final EnumSet<Goal.Flag> flagsSnapshot;
    final boolean hadRunningControlGoal;
    final @Nullable LivingEntity targetSnapshot;
    final @Nullable Object targetRestoreState;
    BrainHostGoal host;
    private @Nullable MoveControl originalMoveControl;
    private @Nullable OverlayMoveControl overlayMoveControl;
    boolean active = true;
    boolean failed;
    private boolean driversStopped;

    BrainAgent(
            Mob mob,
            MobProfile profile,
            List<MechanicsDriver> drivers,
            List<MovementOverlay> overlays,
            EnumSet<Goal.Flag> flagsSnapshot,
            boolean hadRunningControlGoal,
            @Nullable LivingEntity targetSnapshot) {
        this.mob = mob;
        this.profile = profile;
        this.drivers = List.copyOf(drivers);
        this.overlays = List.copyOf(overlays);
        this.flagsSnapshot = EnumSet.noneOf(Goal.Flag.class);
        this.flagsSnapshot.addAll(flagsSnapshot);
        this.hadRunningControlGoal = hadRunningControlGoal;
        this.targetSnapshot = targetSnapshot;
        this.targetRestoreState = profile.captureTargetRestoreState(mob);
    }

    void onHostStart() {
        try {
            this.restoreTargetAfterOldGoalCleanup();
        } catch (RuntimeException exception) {
            this.fail("target restore", exception);
            return;
        }

        for (MechanicsDriver driver : this.drivers) {
            try {
                driver.start();
            } catch (RuntimeException exception) {
                this.fail("start", exception);
                return;
            }
        }
        this.driversStopped = false;
    }

    private void restoreTargetAfterOldGoalCleanup() {
        if (!this.hadRunningControlGoal || this.mob.getTarget() != null) {
            return;
        }

        LivingEntity snapshot = this.targetSnapshot;
        if (snapshot == null || !this.profile.isTargetValid(this.mob, snapshot)) {
            return;
        }

        if (snapshot instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return;
        }

        this.profile.restoreTarget(this.mob, snapshot, this.targetRestoreState);
    }

    void tick() {
        if (!this.active || this.failed) {
            return;
        }

        for (MechanicsDriver driver : this.drivers) {
            try {
                driver.tick();
            } catch (RuntimeException exception) {
                this.fail("tick", exception);
                return;
            }
        }
    }

    void installMoveControlOverlay() {
        if (this.overlays.isEmpty() || this.overlayMoveControl != null) {
            return;
        }

        MoveControl original = this.mob.moveControl;
        if (original.getClass() != MoveControl.class) {
            MobMind.LOGGER.debug(
                    "MobMind skipped movement overlays for {} ({}): custom MoveControl {}",
                    this.mob.getType(),
                    this.mob.getId(),
                    original.getClass().getName());
            return;
        }

        OverlayMoveControl wrapper = new OverlayMoveControl(this.mob, original, this);
        this.originalMoveControl = original;
        this.overlayMoveControl = wrapper;
        this.mob.moveControl = wrapper;
    }

    void restoreMoveControlOverlay() {
        if (this.overlayMoveControl == null) {
            return;
        }

        if (this.mob.moveControl == this.overlayMoveControl && this.originalMoveControl != null) {
            this.mob.moveControl = this.originalMoveControl;
        }

        this.overlayMoveControl = null;
        this.originalMoveControl = null;
    }

    /**
     * Called from the OverlayMoveControl after the vanilla MoveControl output.
     */
    void applyMovementOverlays() {
        if (!this.active || this.failed) {
            return;
        }

        for (MovementOverlay overlay : this.overlays) {
            try {
                overlay.apply(this.mob);
            } catch (RuntimeException exception) {
                this.fail("overlay", exception);
                return;
            }
        }
    }

    void onHostStop() {
        this.stopDrivers();
    }

    void stopDrivers() {
        if (this.driversStopped) {
            return;
        }
        this.driversStopped = true;
        for (int index = this.drivers.size() - 1; index >= 0; index--) {
            try {
                this.drivers.get(index).stop();
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind driver stop failed for {} ({})",
                        this.mob.getType(),
                        this.mob.getId(),
                        exception);
            }
        }
    }

    void fail(String phase, Throwable throwable) {
        if (!this.failed) {
            this.failed = true;
            MobMind.LOGGER.error(
                    "MobMind Brain {} failed for {} ({}); releasing to vanilla on the next full tick",
                    phase,
                    this.mob.getType(),
                    this.mob.getId(),
                    throwable);
        }
    }
}
