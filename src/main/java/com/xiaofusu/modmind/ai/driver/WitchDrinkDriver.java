package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;

import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.monster.Witch;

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
}
