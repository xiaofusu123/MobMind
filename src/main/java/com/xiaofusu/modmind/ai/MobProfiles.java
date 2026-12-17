package com.xiaofusu.modmind.ai;

import java.util.HashMap;
import java.util.Map;

import com.xiaofusu.modmind.ai.profile.BlazeProfile;
import com.xiaofusu.modmind.ai.profile.CreeperProfile;
import com.xiaofusu.modmind.ai.profile.EndermanProfile;
import com.xiaofusu.modmind.ai.profile.EvokerProfile;
import com.xiaofusu.modmind.ai.profile.GhastProfile;
import com.xiaofusu.modmind.ai.profile.GuardianProfile;
import com.xiaofusu.modmind.ai.profile.IllusionerProfile;
import com.xiaofusu.modmind.ai.profile.PhantomProfile;
import com.xiaofusu.modmind.ai.profile.PillagerProfile;
import com.xiaofusu.modmind.ai.profile.RavagerProfile;
import com.xiaofusu.modmind.ai.profile.SkeletonProfile;
import com.xiaofusu.modmind.ai.profile.SpiderProfile;
import com.xiaofusu.modmind.ai.profile.VindicatorProfile;
import com.xiaofusu.modmind.ai.profile.WitchProfile;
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

        BY_TYPE.put(EntityType.PILLAGER, new PillagerProfile());
        BY_TYPE.put(EntityType.VINDICATOR, new VindicatorProfile());
        BY_TYPE.put(EntityType.EVOKER, new EvokerProfile());
        BY_TYPE.put(EntityType.ILLUSIONER, new IllusionerProfile());
        BY_TYPE.put(EntityType.RAVAGER, new RavagerProfile());
        BY_TYPE.put(EntityType.WITCH, new WitchProfile());

        SpiderProfile spiderProfile = new SpiderProfile();
        BY_TYPE.put(EntityType.SPIDER, spiderProfile);
        BY_TYPE.put(EntityType.CAVE_SPIDER, spiderProfile);
        GuardianProfile guardianProfile = new GuardianProfile();
        BY_TYPE.put(EntityType.GUARDIAN, guardianProfile);
        BY_TYPE.put(EntityType.ELDER_GUARDIAN, guardianProfile);
        BY_TYPE.put(EntityType.CREEPER, new CreeperProfile());
        BY_TYPE.put(EntityType.PHANTOM, new PhantomProfile());
    }

    public static MobProfile get(EntityType<?> type) {
        return BY_TYPE.get(type);
    }
}
