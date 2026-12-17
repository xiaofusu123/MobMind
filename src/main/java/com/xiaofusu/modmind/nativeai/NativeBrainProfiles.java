package com.xiaofusu.modmind.nativeai;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.world.entity.EntityType;

public final class NativeBrainProfiles {
    private static final Map<EntityType<?>, NativeBrainProfile> BY_TYPE = new HashMap<>();
    private static boolean bootstrapped;

    private NativeBrainProfiles() {
    }

    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }

        bootstrapped = true;
        PiglinNativeProfile piglin = new PiglinNativeProfile();
        HoglinNativeProfile hoglin = new HoglinNativeProfile();
        BY_TYPE.put(EntityType.PIGLIN, piglin);
        BY_TYPE.put(EntityType.PIGLIN_BRUTE, piglin);
        BY_TYPE.put(EntityType.HOGLIN, hoglin);
        BY_TYPE.put(EntityType.ZOGLIN, hoglin);
        BY_TYPE.put(EntityType.BREEZE, new BreezeNativeProfile());
        BY_TYPE.put(EntityType.WARDEN, new WardenNativeProfile());
        BY_TYPE.put(EntityType.CREAKING, new CreakingNativeProfile());
    }

    public static NativeBrainProfile get(EntityType<?> type) {
        return BY_TYPE.get(type);
    }
}
