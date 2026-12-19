package com.xiaofusu.modmind.ai.driver;

import java.util.UUID;

import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.path.PathEpoch;
import com.xiaofusu.modmind.ai.path.SafeMovement;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.PathfinderMob;
import org.jspecify.annotations.Nullable;

/**
 * Equivalent of {@code MeleeAttackGoal(mob, speed, followingTargetEvenIfNotSeen)}
 * with its vanilla 20 tick attack interval. It also supports the arm-raising
 * aggressive flag used by {@code ZombieAttackGoal}. Target selection remains
 * in the vanilla target selector; this driver never chooses a new target.
 */
public final class MeleeAttackDriver implements MechanicsDriver {
    public enum Tactic {
        DIRECT,
        PRESSURE,
        FLANK
    }

    @FunctionalInterface
    public interface TacticSource {
        Tactic tactic();

        default int epoch() {
            return 0;
        }

        default TacticSnapshot snapshot() {
            return new TacticSnapshot(this.tactic(), this.epoch());
        }
    }

    public record TacticSnapshot(Tactic tactic, int epoch) {
    }

    private static final TacticSource DIRECT_TACTIC = () -> Tactic.DIRECT;

    public enum AggressiveStyle {
        /** Matches the plain MeleeAttackGoal wrapper used by AbstractSkeleton. */
        ALWAYS,
        /** Matches ZombieAttackGoal's raiseArmTicks aggressive flag. */
        ZOMBIE_ARM
    }

    private static final int ATTACK_INTERVAL = 20;

    private final PathfinderMob mob;
    private final double speedModifier;
    private final boolean followTargetEvenIfNotSeen;
    private final int attackInterval;
    private final AggressiveStyle aggressiveStyle;
    private final TacticSource tacticSource;
    private int ticksUntilNextPathRecalculation;
    private int ticksUntilNextAttack;
    private double pathedTargetX;
    private double pathedTargetY;
    private double pathedTargetZ;
    private int raiseArmTicks;
    private @Nullable UUID lastTargetId;
    private Tactic lastTactic = Tactic.DIRECT;
    private int lastTacticEpoch;

    public MeleeAttackDriver(
            PathfinderMob mob,
            double speedModifier,
            boolean followTargetEvenIfNotSeen,
            AggressiveStyle aggressiveStyle) {
        this(mob, speedModifier, followTargetEvenIfNotSeen, aggressiveStyle, DIRECT_TACTIC);
    }

    public MeleeAttackDriver(
            PathfinderMob mob,
            double speedModifier,
            boolean followTargetEvenIfNotSeen,
            AggressiveStyle aggressiveStyle,
            TacticSource tacticSource) {
        this.mob = mob;
        this.speedModifier = speedModifier;
        this.followTargetEvenIfNotSeen = followTargetEvenIfNotSeen;
        this.attackInterval = ATTACK_INTERVAL;
        this.aggressiveStyle = aggressiveStyle;
        this.tacticSource = tacticSource;
    }

    @Override
    public void start() {
        // The old goal's private cooldown is gone; restart from a full vanilla
        // interval so a takeover can never attack sooner than vanilla.
        this.ticksUntilNextAttack = this.attackInterval;
        this.ticksUntilNextPathRecalculation = 0;
        this.pathedTargetX = 0.0D;
        this.pathedTargetY = 0.0D;
        this.pathedTargetZ = 0.0D;
        this.raiseArmTicks = 0;
        this.lastTargetId = null;
        this.lastTactic = Tactic.DIRECT;
        this.lastTacticEpoch = 0;
        this.mob.setAggressive(true);
    }

    @Override
    public void stop() {
        this.mob.setAggressive(false);
        if (!this.mob.isPassenger()) {
            this.mob.getNavigation().stop();
        }
        this.lastTargetId = null;
    }

    @Override
    public void tick() {
        LivingEntity target = this.mob.getTarget();
        if (target == null || !target.isAlive() || target.level() != this.mob.level()) {
            if (this.aggressiveStyle == AggressiveStyle.ZOMBIE_ARM) {
                this.mob.setAggressive(false);
            }
            return;
        }

        UUID targetId = target.getUUID();
        if (!targetId.equals(this.lastTargetId)) {
            this.lastTargetId = targetId;
            this.ticksUntilNextPathRecalculation = 0;
            this.ticksUntilNextAttack = Math.max(this.ticksUntilNextAttack, this.attackInterval);
        }

        TacticSnapshot snapshot = this.tacticSource.snapshot();
        Tactic tactic = snapshot.tactic();
        int tacticEpoch = snapshot.epoch();
        if (tactic != this.lastTactic || tacticEpoch != this.lastTacticEpoch) {
            this.lastTactic = tactic;
            this.lastTacticEpoch = tacticEpoch;
            this.ticksUntilNextPathRecalculation = 0;
            if (!this.mob.isPassenger()) {
                this.mob.getNavigation().stop();
            }
        }

        this.mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        this.ticksUntilNextPathRecalculation = Math.max(this.ticksUntilNextPathRecalculation - 1, 0);

        boolean hasLineOfSight = this.mob.getSensing().hasLineOfSight(target);
        if ((this.followTargetEvenIfNotSeen || hasLineOfSight)
                && this.ticksUntilNextPathRecalculation <= 0) {
            boolean targetMoved = this.pathedTargetX == 0.0D
                    && this.pathedTargetY == 0.0D
                    && this.pathedTargetZ == 0.0D
                    || target.distanceToSqr(this.pathedTargetX, this.pathedTargetY, this.pathedTargetZ) >= 1.0D
                    || this.mob.getRandom().nextFloat() < 0.05F;
            if (!targetMoved && tactic != Tactic.PRESSURE) {
                this.tryAttack(target);
                return;
            }

            this.pathedTargetX = target.getX();
            this.pathedTargetY = target.getY();
            this.pathedTargetZ = target.getZ();
            this.ticksUntilNextPathRecalculation = 4 + this.mob.getRandom().nextInt(7);

            double distanceSq = this.mob.distanceToSqr(target);
            if (distanceSq > 1024.0D) {
                this.ticksUntilNextPathRecalculation += 10;
            } else if (distanceSq > 256.0D) {
                this.ticksUntilNextPathRecalculation += 5;
            }

            if (!this.moveTowardTarget(target, tactic)) {
                this.ticksUntilNextPathRecalculation += 15;
            }
        }

        this.tryAttack(target);
    }

    private boolean moveTowardTarget(LivingEntity target, Tactic tactic) {
        // FLANK lateral bias is applied by the Boids layer; the driver only
        // keeps the tactic/epoch reset and a safe approach path.
        SafeMovement.TargetOutcome outcome = SafeMovement.moveToTarget(
                this.mob,
                target,
                this.speedModifier,
                SafeMovement.TargetPolicy.melee(),
                new PathEpoch(0, this.tacticSource.epoch(), 0, 0));
        return switch (outcome) {
            case SAFE_MOVE, EDGE_MOVE, ENTER_UNSAFE, UNSUPPORTED, KEEP_CURRENT -> true;
            case NO_PATH -> false;
        };
    }

    private void tryAttack(LivingEntity target) {
        this.ticksUntilNextAttack = Math.max(this.ticksUntilNextAttack - 1, 0);
        if (this.ticksUntilNextAttack <= 0
                && this.mob.isWithinMeleeAttackRange(target)
                && this.mob.getSensing().hasLineOfSight(target)) {
            this.ticksUntilNextAttack = this.attackInterval;
            this.mob.swing(InteractionHand.MAIN_HAND);
            if (this.mob.level() instanceof ServerLevel serverLevel) {
                this.mob.doHurtTarget(serverLevel, target);
            }
        }

        if (this.aggressiveStyle == AggressiveStyle.ZOMBIE_ARM) {
            this.raiseArmTicks++;
            boolean raiseArm = this.raiseArmTicks >= 5
                    && this.ticksUntilNextAttack < this.attackInterval / 2;
            this.mob.setAggressive(raiseArm);
        }
    }
}
