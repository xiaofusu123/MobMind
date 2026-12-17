package com.xiaofusu.modmind.ai;

import java.util.HashMap;
import java.util.Map;

import com.xiaofusu.modmind.ai.profile.BlazeProfile;
import com.xiaofusu.modmind.ai.profile.EndermanProfile;
import com.xiaofusu.modmind.ai.profile.GhastProfile;
import com.xiaofusu.modmind.ai.profile.SkeletonProfile;
import com.xiaofusu.modmind.ai.profile.ZombieProfile;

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

        ZombieProfile zombieProfile = new ZombieProfile();
        BY_TYPE.put(EntityType.ZOMBIE, zombieProfile);
        BY_TYPE.put(EntityType.HUSK, zombieProfile);
        BY_TYPE.put(EntityType.DROWNED, zombieProfile);
        BY_TYPE.put(EntityType.ZOMBIE_VILLAGER, zombieProfile);
        BY_TYPE.put(EntityType.ZOMBIFIED_PIGLIN, zombieProfile);

        SkeletonProfile skeletonProfile = new SkeletonProfile();
        BY_TYPE.put(EntityType.SKELETON, skeletonProfile);
        BY_TYPE.put(EntityType.STRAY, skeletonProfile);
        BY_TYPE.put(EntityType.BOGGED, skeletonProfile);
        BY_TYPE.put(EntityType.PARCHED, skeletonProfile);
        BY_TYPE.put(EntityType.WITHER_SKELETON, skeletonProfile);
    }

    public static MobProfile get(EntityType<?> type) {
        return BY_TYPE.get(type);
    }
}
