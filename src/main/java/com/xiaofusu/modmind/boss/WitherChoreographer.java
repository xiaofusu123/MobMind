package com.xiaofusu.modmind.boss;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * D-31: a narrow, server-side choreography layer for the vanilla WitherBoss.
 *
 * <p>The layer never installs a Goal, never blocks vanilla control flags and
 * never reimplements skull damage, cooldowns or flight physics. It only
 * reorders the existing side-head target scan, aligns already-due side-head
 * shots with the main head's natural 40 tick shot, records a transient hurt
 * response marker, and biases the vanilla flight target toward a breakable
 * obstruction during the vanilla destroy-blocks window.</p>
 */
public final class WitherChoreographer {
    /** D-31 alignment window, anchored on the main head's natural shot. */
    public static final int COMBO_WINDOW_TICKS = 10;
    private static final double SIDE_LOCK_RANGE_SQR = 30.0D * 30.0D;

    private static final Map<WitherBoss, State> STATES = new WeakHashMap<>();

    private static final class State {
        boolean hurtResponsePending;
        int comboEndTick = -1;
        int comboTargetId = -1;
        final int[] savedSideTargets = new int[2];
        final boolean[] sideAssigned = new boolean[2];
        Vec3 breakAim;
    }

    private WitherChoreographer() {
    }

    private static boolean enabled() {
        return MobMindConfig.ENABLE_WITHER_BOSS_AI.getAsBoolean();
    }

    private static State state(WitherBoss wither) {
        return STATES.computeIfAbsent(wither, ignored -> new State());
    }

    /**
     * Side-head spread preference. The vanilla 20 block scan and
     * LIVING_ENTITY_SELECTOR have already produced the candidate list; we only
     * narrow it by preference and leave the uniform vanilla random pick over
     * the returned subset untouched.
     *
     * @param sideHead 1 for DATA_TARGET_B, 2 for DATA_TARGET_C
     */
    public static List<LivingEntity> filterSideCandidates(
            WitherBoss wither,
            int sideHead,
            List<LivingEntity> candidates) {
        if (candidates == null || candidates.size() < 2 || !enabled()
                || wither.getInvulnerableTicks() > 0 || !wither.isAlive()) {
            return candidates;
        }
        State state = STATES.get(wither);
        if (state != null && state.comboTargetId > 0 && wither.tickCount <= state.comboEndTick) {
            return candidates;
        }
        int otherSide = sideHead == 1 ? 2 : 1;
        int otherTarget = wither.getAlternativeTarget(otherSide);
        int mainTarget = wither.getTarget() == null ? 0 : wither.getTarget().getId();
        List<LivingEntity> avoidOtherAndMain = new ArrayList<>(candidates.size());
        List<LivingEntity> avoidOther = new ArrayList<>(candidates.size());
        List<LivingEntity> avoidMain = new ArrayList<>(candidates.size());
        for (LivingEntity candidate : candidates) {
            int id = candidate.getId();
            boolean isOther = otherTarget > 0 && id == otherTarget;
            boolean isMain = mainTarget > 0 && id == mainTarget;
            if (!isOther && !isMain) {
                avoidOtherAndMain.add(candidate);
            }
            if (!isOther) {
                avoidOther.add(candidate);
            }
            if (!isMain) {
                avoidMain.add(candidate);
            }
        }
        if (!avoidOtherAndMain.isEmpty()) {
            return avoidOtherAndMain;
        }
        if (!avoidOther.isEmpty()) {
            return avoidOther;
        }
        if (!avoidMain.isEmpty()) {
            return avoidMain;
        }
        return candidates;
    }

    /**
     * Opens a three-head window only when both side heads are already inside
     * their vanilla lock conditions for the vanilla main target and their next
     * natural update falls inside the short alignment window.
     */
    public static void onMainHeadFired(
            WitherBoss wither,
            LivingEntity target,
            int tick,
            int invulnerableTicks,
            int sideDueOne,
            int sideDueTwo) {
        if (!enabled() || invulnerableTicks > 0 || target == null || !wither.isAlive()) {
            return;
        }
        State existing = STATES.get(wither);
        if (existing != null && existing.comboTargetId > 0) {
            cancelCombo(wither, existing);
        }
        if (!isLegalFocusTarget(wither, target)) {
            return;
        }
        if (sideDueOne > tick + COMBO_WINDOW_TICKS || sideDueTwo > tick + COMBO_WINDOW_TICKS) {
            return;
        }
        State state = state(wither);
        for (int side = 0; side < 2; side++) {
            state.savedSideTargets[side] = wither.getAlternativeTarget(side + 1);
            state.sideAssigned[side] = true;
            wither.setAlternativeTarget(side + 1, target.getId());
        }
        state.comboTargetId = target.getId();
        state.comboEndTick = tick + COMBO_WINDOW_TICKS;
        state.hurtResponsePending = false;
    }

    /**
     * Restores the pre-window side target immediately after that head fired,
     * so the one-shot focus does not become a permanent retarget.
     */
    public static void onSideHeadFired(WitherBoss wither, int sideIndex) {
        if (sideIndex < 0 || sideIndex > 1) {
            return;
        }
        State state = STATES.get(wither);
        if (state == null || state.comboTargetId <= 0 || !state.sideAssigned[sideIndex]) {
            return;
        }
        if (wither.getAlternativeTarget(sideIndex + 1) == state.comboTargetId) {
            wither.setAlternativeTarget(sideIndex + 1, state.savedSideTargets[sideIndex]);
        }
        state.sideAssigned[sideIndex] = false;
    }

    /** The next success hurt only arms the next qualified combo target choice. */
    public static void onSuccessfulHurt(WitherBoss wither) {
        if (!enabled() || wither.getInvulnerableTicks() > 0) {
            return;
        }
        state(wither).hurtResponsePending = true;
    }

    /** Called before the vanilla AI body runs; cleans stale transients first. */
    public static void onServerAiStart(WitherBoss wither, int tick, int invulnerableTicks) {
        if (!enabled()) {
            State state = STATES.remove(wither);
            if (state != null) {
                cancelCombo(wither, state);
            }
            return;
        }
        State state = STATES.get(wither);
        if (state == null) {
            return;
        }
        if (invulnerableTicks > 0 || !wither.isAlive()) {
            cancelCombo(wither, state);
            state.hurtResponsePending = false;
            state.breakAim = null;
            return;
        }
        if (state.comboTargetId > 0) {
            if (tick > state.comboEndTick) {
                cancelCombo(wither, state);
            } else {
                Entity entity = wither.level().getEntity(state.comboTargetId);
                LivingEntity mainTarget = wither.getTarget();
                boolean mainStillFocus = mainTarget != null
                        && mainTarget.getId() == state.comboTargetId
                        && mainTarget.isAlive()
                        && wither.canAttack(mainTarget);
                if (!(entity instanceof LivingEntity focus) || !focus.isAlive() || !mainStillFocus) {
                    cancelCombo(wither, state);
                }
            }
        }
    }

    /** Called after the vanilla AI body runs; expires a finished window. */
    public static void onServerAiEnd(WitherBoss wither, int tick, int invulnerableTicks) {
        if (!enabled()) {
            State state = STATES.remove(wither);
            if (state != null) {
                cancelCombo(wither, state);
            }
            return;
        }
        State state = STATES.get(wither);
        if (state == null) {
            return;
        }
        if (invulnerableTicks > 0 || !wither.isAlive() || tick > state.comboEndTick) {
            cancelCombo(wither, state);
        }
    }

    private static boolean isLegalFocusTarget(WitherBoss wither, LivingEntity target) {
        return target.isAlive()
                && wither.canAttack(target)
                && !target.getType().is(EntityTypeTags.WITHER_FRIENDS)
                && wither.distanceToSqr(target) <= SIDE_LOCK_RANGE_SQR
                && wither.hasLineOfSight(target);
    }

    private static void cancelCombo(WitherBoss wither, State state) {
        for (int side = 0; side < 2; side++) {
            if (state.sideAssigned[side]) {
                if (wither.getAlternativeTarget(side + 1) == state.comboTargetId) {
                    wither.setAlternativeTarget(side + 1, state.savedSideTargets[side]);
                }
                state.sideAssigned[side] = false;
            }
        }
        state.comboTargetId = -1;
        state.comboEndTick = -1;
        state.savedSideTargets[0] = 0;
        state.savedSideTargets[1] = 0;
    }

    /**
     * Prepares the vanilla-flight aim point for the obstruction-approach
     * component. It is active only while vanilla's own destroy-blocks timer is
     * running after a real hurt, the main target has no line of sight, and the
     * first obstruction is a block vanilla would allow the wither to destroy.
     */
    public static void prepareBreakAim(WitherBoss wither, int destroyBlocksTick, int invulnerableTicks) {
        State state = STATES.get(wither);
        Vec3 aim = null;
        if (enabled() && destroyBlocksTick > 0 && invulnerableTicks <= 0 && wither.isAlive()) {
            LivingEntity target = wither.getTarget();
            if (target != null && target.isAlive() && !wither.hasLineOfSight(target)) {
                aim = findBreakAim(wither, target);
            }
        }
        if (aim != null) {
            state(wither).breakAim = aim;
        } else if (state != null) {
            state.breakAim = null;
        }
    }

    private static Vec3 findBreakAim(WitherBoss wither, LivingEntity target) {
        Level level = wither.level();
        if (!(level instanceof ServerLevel serverLevel)
                || !serverLevel.getGameRules().get(GameRules.MOB_GRIEFING)) {
            return null;
        }
        Vec3 start = new Vec3(wither.getX(), wither.getEyeY(), wither.getZ());
        Vec3 end = new Vec3(target.getX(), target.getEyeY(), target.getZ());
        if (start.distanceToSqr(end) > 128.0D * 128.0D) {
            return null;
        }
        BlockHitResult hit = level.clip(new ClipContext(
                start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, wither));
        if (hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState blockState = level.getBlockState(pos);
        if (blockState.isAir()
                || blockState.is(BlockTags.WITHER_IMMUNE)
                || !blockState.canEntityDestroy(level, pos, wither)) {
            return null;
        }
        return Vec3.atCenterOf(pos);
    }

    /** Replaces the target coordinates vanilla reads in aiStep while aiming. */
    public static double adjustX(WitherBoss wither, double original) {
        Vec3 aim = currentAim(wither);
        return aim == null ? original : aim.x;
    }

    public static double adjustY(WitherBoss wither, double original) {
        Vec3 aim = currentAim(wither);
        return aim == null ? original : aim.y;
    }

    public static double adjustZ(WitherBoss wither, double original) {
        Vec3 aim = currentAim(wither);
        return aim == null ? original : aim.z;
    }

    private static Vec3 currentAim(WitherBoss wither) {
        if (!enabled()) {
            return null;
        }
        State state = STATES.get(wither);
        return state == null ? null : state.breakAim;
    }

    public static boolean isComboActive(WitherBoss wither, int tick) {
        State state = STATES.get(wither);
        return state != null && state.comboTargetId > 0 && tick <= state.comboEndTick;
    }

    public static boolean isHurtResponsePending(WitherBoss wither) {
        State state = STATES.get(wither);
        return state != null && state.hurtResponsePending;
    }

    public static Vec3 breakAim(WitherBoss wither) {
        State state = STATES.get(wither);
        return state == null ? null : state.breakAim;
    }

    /** Test/cleanup helper: removes every transient state for one wither. */
    public static void clearState(WitherBoss wither) {
        State state = STATES.remove(wither);
        if (state != null) {
            cancelCombo(wither, state);
        }
    }
}
