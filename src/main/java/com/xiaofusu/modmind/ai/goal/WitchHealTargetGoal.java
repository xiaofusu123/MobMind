package com.xiaofusu.modmind.ai.goal;

import java.util.Comparator;
import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.goal.target.NearestHealableRaiderTargetGoal;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.raid.Raider;

/**
 * Replaces the vanilla nearest-raider selection with the narrowed Witch heal
 * candidate rules: only injured raid raiders, skip Regeneration targets above
 * 4 health, prioritise the lowest health fraction and then the nearest
 * candidate. The vanilla 50% gate, 500-tick search interval, 100-tick
 * cooldown and raider selector (active raid, not a witch) are inherited.
 * Combat targets are still selected by the unchanged vanilla target goals.
 */
public final class WitchHealTargetGoal extends NearestHealableRaiderTargetGoal<Raider> {
    public WitchHealTargetGoal(Witch witch) {
        super(
                witch,
                Raider.class,
                true,
                (entity, level) -> witch.hasActiveRaid() && entity.getType() != EntityType.WITCH);
    }

    @Override
    protected void findTarget() {
        if (!MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()
                || !MobMindConfig.ENABLE_WITCH.getAsBoolean()) {
            super.findTarget();
            return;
        }

        ServerLevel level = getServerLevel(this.mob);
        this.targetConditions.range(this.getFollowDistance());
        List<Raider> candidates = level.getEntitiesOfClass(
                Raider.class,
                this.getTargetSearchArea(this.getFollowDistance()),
                candidate -> candidate != this.mob
                        && candidate.isAlive()
                        && !candidate.isRemoved()
                        && needsHealing(candidate)
                        && this.targetConditions.test(level, this.mob, candidate));
        if (candidates.isEmpty()) {
            this.target = null;
            return;
        }

        candidates.sort(Comparator
                .comparingDouble(WitchHealTargetGoal::healthFraction)
                .thenComparingDouble(candidate -> this.mob.distanceToSqr(candidate))
                .thenComparingInt(Entity::getId));
        this.target = candidates.get(0);
    }

    public static boolean needsHealing(Raider raider) {
        return raider.getHealth() < raider.getMaxHealth()
                && !(raider.hasEffect(MobEffects.REGENERATION) && raider.getHealth() > 4.0F);
    }

    private static double healthFraction(Raider raider) {
        float maxHealth = raider.getMaxHealth();
        return maxHealth <= 0.0F ? 1.0D : (double)raider.getHealth() / maxHealth;
    }
}
