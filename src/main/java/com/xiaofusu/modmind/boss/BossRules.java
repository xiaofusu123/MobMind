package com.xiaofusu.modmind.boss;

import com.xiaofusu.modmind.MobMind;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;
import net.minecraft.world.level.gamerules.GameRules;
import net.neoforged.neoforge.event.RegisterGameRuleCategoryEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/**
 * World-scoped D-32 controls. These are real vanilla-style game rules so they
 * appear in the world creation "Game Rules" screen and can be changed with
 * {@code /gamerule}. The D-30/D-31 AI switches stay server config options.
 */
public final class BossRules {
    public static final GameRuleCategory CATEGORY = new GameRuleCategory(
            Identifier.fromNamespaceAndPath(MobMind.MODID, "boss"));

    public static GameRule<Boolean> BOSS_ENHANCEMENT;
    public static GameRule<Integer> WITHER_MAX_HEALTH;
    public static GameRule<Integer> ENDER_DRAGON_MAX_HEALTH;

    private BossRules() {
    }

    public static void onRegister(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.GAME_RULE)) {
            return;
        }
        BOSS_ENHANCEMENT = GameRules.registerBoolean(
                MobMind.MODID + ":boss_enhancement", CATEGORY, false);
        WITHER_MAX_HEALTH = GameRules.registerInteger(
                MobMind.MODID + ":wither_max_health", CATEGORY, 600, 1, 100000);
        ENDER_DRAGON_MAX_HEALTH = GameRules.registerInteger(
                MobMind.MODID + ":ender_dragon_max_health", CATEGORY, 1000, 1, 100000);
    }

    public static void onRegisterCategory(RegisterGameRuleCategoryEvent event) {
        event.register(CATEGORY);
    }

    public static boolean bossEnhancement(ServerLevel level) {
        GameRule<Boolean> rule = BOSS_ENHANCEMENT;
        return rule != null && level.getGameRules().get(rule);
    }

    public static int witherMaxHealth(ServerLevel level) {
        GameRule<Integer> rule = WITHER_MAX_HEALTH;
        return rule == null ? BossEnhancement.WITHER_DEFAULT_MAX_HEALTH : level.getGameRules().get(rule);
    }

    public static int enderDragonMaxHealth(ServerLevel level) {
        GameRule<Integer> rule = ENDER_DRAGON_MAX_HEALTH;
        return rule == null
                ? BossEnhancement.ENDER_DRAGON_DEFAULT_MAX_HEALTH
                : level.getGameRules().get(rule);
    }
}
