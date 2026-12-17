package com.xiaofusu.modmind.ai.driver;

import java.util.List;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Equivalent of {@code Phantom.PhantomSweepAttackGoal} plus the bounded SWOOP
 * move-target choice. Only SWOOP with a valid target is driven; CIRCLE and the
 * anchor/strategy goals stay vanilla. Cat scan/hiss/abort, 0.2-inflated hit
 * test, 1039 event, collision/hurt cancellation, and the stop cleanup are
 * reproduced. Move-target lead and clearance lift are bounded so the hit box
 * test and PhantomMoveControl/travel physics remain the only hit source.
 */
public final class PhantomSweepDriver implements MechanicsDriver {
    private static final int CAT_SEARCH_TICK_DELAY = 20;
    private static final double CAT_SEARCH_RADIUS = 16.0D;
    private static final double HIT_BOX_INFLATE = 0.2D;
    private static final int SWOOP_HIT_SOUND_EVENT = 1039;
    private static final double LEAD_TICKS = 4.0D;
    private static final double MAX_HORIZONTAL_LEAD = 3.0D;
    private static final double MAX_VERTICAL_LEAD = 1.5D;
    private static final double CLEARANCE_LIFT = 1.5D;

    private final Phantom phantom;
    private boolean isScaredOfCat;
    private int catSearchTick;

    public PhantomSweepDriver(Phantom phantom) {
        this.phantom = phantom;
    }

    @Override
    public void start() {
        this.isScaredOfCat = false;
        this.catSearchTick = 0;
    }

    @Override
    public void stop() {
        // A sweep that already ended (hit, collision, hurt, cat, invalid target)
        // performs the vanilla Goal.stop cleanup. An external release while the
        // phase is still SWOOP with a usable target leaves target/phase alone so
        // the vanilla PhantomSweepAttackGoal can resume on the next full tick.
        if (!this.isSweepTargetUsable()) {
            this.endSweep();
        }
    }

    @Override
    public void tick() {
        if (!AiTickClock.isFullAiTick(this.phantom)) {
            return;
        }

        if (!this.isSweepTargetUsable()) {
            this.endSweep();
            return;
        }

        if (this.phantom.tickCount > this.catSearchTick) {
            this.catSearchTick = this.phantom.tickCount + CAT_SEARCH_TICK_DELAY;
            List<Cat> cats = this.phantom.level().getEntitiesOfClass(
                    Cat.class,
                    this.phantom.getBoundingBox().inflate(CAT_SEARCH_RADIUS),
                    EntitySelector.ENTITY_STILL_ALIVE);
            for (Cat cat : cats) {
                cat.hiss();
            }

            this.isScaredOfCat = !cats.isEmpty();
        }

        if (this.isScaredOfCat) {
            this.endSweep();
            return;
        }

        LivingEntity target = this.phantom.getTarget();
        if (target == null) {
            return;
        }

        this.phantom.moveTargetPoint = this.chooseMoveTarget(target);
        if (this.phantom.getBoundingBox().inflate(HIT_BOX_INFLATE).intersects(target.getBoundingBox())) {
            this.phantom.doHurtTarget((ServerLevel)this.phantom.level(), target);
            this.phantom.attackPhase = Phantom.AttackPhase.CIRCLE;
            if (!this.phantom.isSilent()) {
                this.phantom.level().levelEvent(
                        SWOOP_HIT_SOUND_EVENT,
                        this.phantom.blockPosition(),
                        0);
            }
        } else if (this.phantom.horizontalCollision || this.phantom.hurtTime > 0) {
            this.phantom.attackPhase = Phantom.AttackPhase.CIRCLE;
        }
    }

    /**
     * A sweep target is only usable while the phase is still SWOOP and the
     * target passes the same alive / creative / spectator checks as vanilla.
     */
    private boolean isSweepTargetUsable() {
        if (this.phantom.attackPhase != Phantom.AttackPhase.SWOOP) {
            return false;
        }

        LivingEntity target = this.phantom.getTarget();
        if (target == null || !target.isAlive()) {
            return false;
        }

        return !(target instanceof Player player && (player.isSpectator() || player.isCreative()));
    }

    private void endSweep() {
        this.phantom.setTarget(null);
        this.phantom.attackPhase = Phantom.AttackPhase.CIRCLE;
    }

    /**
     * Bounded lead toward the target's future position, with a small vertical
     * clearance lift when the direct approach is blocked or colliding. The
     * result is only a PhantomMoveControl target point, never a path or a
     * forced velocity, so the vanilla steering and hit check still decide.
     */
    private Vec3 chooseMoveTarget(LivingEntity target) {
        Vec3 velocity = target.getDeltaMovement();
        double dx = target.getX() - this.phantom.getX();
        double dz = target.getZ() - this.phantom.getZ();
        double horizontalSq = dx * dx + dz * dz;

        Vec3 point = new Vec3(target.getX(), target.getY(0.5), target.getZ());
        if (horizontalSq > 4.0D) {
            Vec3 lead = new Vec3(velocity.x, 0.0D, velocity.z).scale(LEAD_TICKS);
            double maxLead = Math.min(MAX_HORIZONTAL_LEAD, Math.sqrt(horizontalSq) * 0.5D);
            double leadLength = lead.length();
            if (leadLength > maxLead && leadLength > 1.0E-6D) {
                lead = lead.normalize().scale(maxLead);
            }

            point = point.add(lead);
        }

        double verticalLead = Mth.clamp(velocity.y * LEAD_TICKS, -MAX_VERTICAL_LEAD, MAX_VERTICAL_LEAD);
        point = new Vec3(point.x, target.getY(0.5) + verticalLead, point.z);

        if (this.phantom.horizontalCollision || this.approachBlocked(point)) {
            point = new Vec3(point.x, point.y + CLEARANCE_LIFT, point.z);
        }

        return point;
    }

    private boolean approachBlocked(Vec3 point) {
        BlockHitResult hit = this.phantom.level().clip(new ClipContext(
                this.phantom.getEyePosition(),
                point,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                this.phantom));
        return hit.getType() == HitResult.Type.BLOCK;
    }
}
