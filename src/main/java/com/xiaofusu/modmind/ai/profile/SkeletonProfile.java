package com.xiaofusu.modmind.ai.profile;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfile;
import com.xiaofusu.modmind.ai.path.PathBackend;
import com.xiaofusu.modmind.ai.driver.BowAttackDriver;
import com.xiaofusu.modmind.ai.driver.MeleeAttackDriver;
import com.xiaofusu.modmind.ai.driver.SkeletonCombatDriver;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;

/**
 * GoalSelector profile for skeleton, stray, bogged, parched (bow) and wither
 * skeleton (melee). The weapon hand and concrete attack interval are read from
 * the entity; weapon-goal reassessment remains vanilla (non-bow states release
 * back to vanilla instead of entering a mismatched Brain mode).
 */
public final class SkeletonProfile implements MobProfile {
    @Override
    public boolean canActivate(Mob mob) {
        if (!(mob instanceof AbstractSkeleton skeleton) || !MobMindConfig.ENABLE_SKELETON.getAsBoolean()) {
            return false;
        }

        if (!this.hasGroundNavigation(skeleton) || this.isExcludedState(skeleton)) {
            return false;
        }

        if (skeleton instanceof WitherSkeleton) {
            return !isBowSelectedByReassess(skeleton);
        }

        return skeleton.getMainHandItem().getItem() instanceof BowItem;
    }

    @Override
    public boolean shouldRelease(Mob mob) {
        if (!(mob instanceof AbstractSkeleton skeleton) || !MobMindConfig.ENABLE_SKELETON.getAsBoolean()) {
            return true;
        }

        if (!this.hasGroundNavigation(skeleton) || this.isExcludedState(skeleton)) {
            return true;
        }

        if (skeleton instanceof WitherSkeleton) {
            return isBowSelectedByReassess(skeleton);
        }

        return !(skeleton.getMainHandItem().getItem() instanceof BowItem);
    }

    @Override
    public PathBackend preferredPathBackend(Mob mob) {
        return PathBackend.LAYERED;
    }

    @Override
    public List<MechanicsDriver> createDrivers(Mob mob) {
        AbstractSkeleton skeleton = (AbstractSkeleton)mob;
        MechanicsDriver attack;
        if (skeleton instanceof WitherSkeleton) {
            attack = new MeleeAttackDriver(
                    skeleton,
                    1.2D,
                    false,
                    MeleeAttackDriver.AggressiveStyle.ALWAYS);
        } else {
            attack = new BowAttackDriver(skeleton);
        }

        return List.of(new SkeletonCombatDriver(skeleton, attack));
    }

    private boolean hasGroundNavigation(AbstractSkeleton skeleton) {
        return skeleton.getNavigation() instanceof GroundPathNavigation;
    }

    private boolean isExcludedState(AbstractSkeleton skeleton) {
        return skeleton instanceof Skeleton base && base.isFreezeConverting();
    }

    /**
     * Mirrors AbstractSkeleton.reassessWeaponGoal's weapon-hand test.
     */
    private static boolean isBowSelectedByReassess(AbstractSkeleton skeleton) {
        InteractionHand hand = ProjectileUtil.getWeaponHoldingHand(
                skeleton,
                item -> item instanceof BowItem);
        return skeleton.getItemInHand(hand).getItem() instanceof BowItem;
    }
}
