package com.xiaofusu.modmind.ai;

import java.util.HashMap;
import java.util.Map;

import com.xiaofusu.modmind.ai.profile.BlazeProfile;
import com.xiaofusu.modmind.ai.profile.EndermanProfile;
import com.xiaofusu.modmind.ai.profile.GhastProfile;

import net.minecraft.world.entity.EntityType;

/**
 * GoalSelector profiles currently covered by MobMind. Shulker and Endermite
 * are deliberately absent: their plan documents keep them vanilla.
 */
public final class MobProfiles {
    private static final Map<EntityType<?>, MobProfile> BY_TYPE = new HashMap<>();
    private static boolean bootstrapped;

    private MobProfiles() {
    }

    public static void bootstrap() {
        if (bootstrapped) {
            return;
        }

        bootstrapped = true;
        BY_TYPE.put(EntityType.ENDERMAN, new EndermanProfile());
        BY_TYPE.put(EntityType.BLAZE, new BlazeProfile());
        BY_TYPE.put(EntityType.GHAST, new GhastProfile());
    }

    public static MobProfile get(EntityType<?> type) {
        return BY_TYPE.get(type);
    }
}
