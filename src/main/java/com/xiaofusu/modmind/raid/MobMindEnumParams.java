package com.xiaofusu.modmind.raid;

import java.util.function.Supplier;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.raid.Raider;

/**
 * Parameters for the NeoForge data-driven enum extension of
 * {@code Raid.RaiderType}. The added entry is named MOBMIND_ILLUSIONER and is
 * appended after RAVAGER, keeping all vanilla ordinals, spawn counts, wave
 * order and first-leader selection unchanged.
 */
public final class MobMindEnumParams {
    private static final int[] SPAWNS_PER_WAVE_BEFORE_BONUS = {0, 0, 0, 0, 0, 1, 0, 1};

    private MobMindEnumParams() {
    }

    public static Object getIllusionerRaiderTypeParameter(int parameterIndex, Class<?> expectedType) {
        return expectedType.cast(switch (parameterIndex) {
            case 0 -> (Supplier<EntityType<? extends Raider>>)() -> EntityType.ILLUSIONER;
            case 1 -> SPAWNS_PER_WAVE_BEFORE_BONUS.clone();
            default -> throw new IllegalArgumentException(
                    "Unexpected RaiderType constructor parameter index: " + parameterIndex);
        });
    }
}
