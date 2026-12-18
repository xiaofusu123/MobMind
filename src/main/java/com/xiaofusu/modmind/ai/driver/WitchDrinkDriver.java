package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;

import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.phys.Vec3;

/**
 * Deterministic self-drink policy. The drink/consume flow itself stays in
 * vanilla {@code Witch.aiStep}; a narrow mixin redirects only its four random
 * rolls while the Brain is active. Returning 0 makes each existing
 * {@code random < chance && condition} clause depend solely on the vanilla
 * condition, which yields the fixed priority:
 * water breathing, fire resistance, healing, swiftness. Each redirected call
 * site still consumes its original random value.
 */
public final class WitchDrinkDriver {
    private WitchDrinkDriver() {
    }

    public static float overrideRandom(Witch witch, RandomSource random) {
        float original = random.nextFloat();
        if (!MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()
                || !MobMindConfig.ENABLE_WITCH.getAsBoolean()
                || !ActivationEngine.isActive(witch)) {
            return original;
        }

        return 0.0F;
    }

    /**
     * Vanilla swiftness self-drink when following the shared squad route.
     * The potion, duration, use time and drinking speed modifier stay vanilla.
     */
    public static boolean followSwiftnessEligible(Witch witch) {
        if (!MobMindConfig.ENABLE_RAID_SQUAD.getAsBoolean()
                || !MobMindConfig.ENABLE_WITCH.getAsBoolean()
                || witch.getTarget() != null
                || witch.hasEffect(MobEffects.SPEED)
                || !RaidSquadService.isSharedGoalRunning(witch)) {
            return false;
        }

        Vec3 anchor = RaidSquadService.followAnchor(witch);
        return anchor != null && witch.position().distanceToSqr(anchor) > 121.0D;
    }

    public static float swiftnessOverrideRandom(Witch witch, RandomSource random) {
        float original = random.nextFloat();
        if (MobMindConfig.ENABLE_TACTICAL_BRAINS.getAsBoolean()
                && MobMindConfig.ENABLE_WITCH.getAsBoolean()
                && ActivationEngine.isActive(witch)) {
            return 0.0F;
        }

        return followSwiftnessEligible(witch) ? 0.0F : original;
    }

    public static LivingEntity swiftnessTarget(Witch witch, LivingEntity original) {
        return followSwiftnessEligible(witch) ? witch : original;
    }

    public static double swiftnessDistanceSq(Witch witch, double original) {
        return followSwiftnessEligible(witch) ? 200.0D : original;
    }
}
