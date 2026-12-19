package com.xiaofusu.modmind.boss;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.server.level.ServerLevel;

/** Applies the configured max health to the wither and the ender dragon. */
public final class BossEnhancement {
    public static final double WITHER_VANILLA_MAX_HEALTH = 300.0D;
    public static final double ENDER_DRAGON_VANILLA_MAX_HEALTH = 200.0D;
    public static final int WITHER_DEFAULT_MAX_HEALTH = 600;
    public static final int ENDER_DRAGON_DEFAULT_MAX_HEALTH = 1000;
    private static final Map<Entity, Applied> APPLIED = new WeakHashMap<>();

    private BossEnhancement() {
    }

    private record Applied(double desired) {
    }

    /** Applies the configured max health when a boss enters a level. */
    public static void onMobJoin(Mob mob, boolean loadedFromDisk) {
        ensureApplied(mob, !loadedFromDisk);
    }

    /** Applies the configured max health when the rule value or entity state changes. */
    public static void ensureApplied(Entity entity) {
        ensureApplied(entity, false);
    }

    private static void ensureApplied(Entity entity, boolean freshSpawn) {
        if (entity == null || entity.level() == null || entity.level().isClientSide()) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!(entity instanceof WitherBoss) && !(entity instanceof EnderDragon)) {
            return;
        }
        LivingEntity living = (LivingEntity) entity;
        AttributeInstance maxHealth = living.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth == null) {
            return;
        }
        boolean wither = entity instanceof WitherBoss;
        double desired;
        boolean enhancement = BossRules.bossEnhancement(serverLevel);
        if (enhancement) {
            int configured = wither
                    ? BossRules.witherMaxHealth(serverLevel)
                    : BossRules.enderDragonMaxHealth(serverLevel);
            int fallback = wither ? WITHER_DEFAULT_MAX_HEALTH : ENDER_DRAGON_DEFAULT_MAX_HEALTH;
            desired = configured > 0 ? configured : fallback;
        } else {
            desired = wither ? WITHER_VANILLA_MAX_HEALTH : ENDER_DRAGON_VANILLA_MAX_HEALTH;
        }
        double oldBase = maxHealth.getBaseValue();
        boolean wasFull = oldBase > 0.0D && living.getHealth() >= oldBase - 1.0E-4D;
        Applied applied = APPLIED.get(entity);
        boolean baseChanged = false;
        if (applied == null || applied.desired() != desired) {
            if (oldBase != desired) {
                maxHealth.setBaseValue(desired);
                baseChanged = true;
            }
        }
        APPLIED.put(entity, new Applied(desired));
        if (baseChanged) {
            float newMax = living.getMaxHealth();
            if (living.getHealth() > newMax) {
                living.setHealth(newMax);
            }
        }
        // Keep damaged bosses at their current health.
        if (enhancement && (freshSpawn || (baseChanged && wasFull))) {
            living.setHealth(living.getMaxHealth());
        }
    }
}
