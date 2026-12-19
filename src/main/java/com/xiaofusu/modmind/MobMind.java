package com.xiaofusu.modmind;

import java.util.Arrays;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.boss.BossRules;
import com.xiaofusu.modmind.gametest.MobMindGameTests;
import com.xiaofusu.modmind.nativeai.NativeBrainProfiles;

import net.minecraft.world.entity.raid.Raid;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(MobMind.MODID)
public class MobMind {
    public static final String MODID = "mobmind";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MobMind(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, MobMindConfig.SPEC);
        MobProfiles.bootstrap();
        NativeBrainProfiles.bootstrap();
        ContextService.bootstrap();
        modEventBus.addListener(BossRules::onRegister);
        modEventBus.addListener(BossRules::onRegisterCategory);
        modEventBus.addListener(MobMindGameTests::register);
        LOGGER.debug("Raid.RaiderType values: {}", Arrays.toString(Raid.RaiderType.values()));
    }
}
