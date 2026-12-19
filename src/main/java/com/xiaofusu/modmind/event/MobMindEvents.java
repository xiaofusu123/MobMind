package com.xiaofusu.modmind.event;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.goal.WitchTargeting;
import com.xiaofusu.modmind.ai.path.ChunkVersions;
import com.xiaofusu.modmind.ai.path.LayeredPathService;
import com.xiaofusu.modmind.ai.path.PathService;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;
import com.xiaofusu.modmind.ai.role.RaidRoleService;
import com.xiaofusu.modmind.boss.BossEnhancement;
import com.xiaofusu.modmind.composite.CompositeControl;
import com.xiaofusu.modmind.nativeai.NativeBrainManager;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Witch;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

@EventBusSubscriber(modid = MobMind.MODID)
public final class MobMindEvents {
    private MobMindEvents() {
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof Mob mob) {
            ActivationEngine.onMobJoin(level, mob);
            CompositeControl.onMobJoin(level, mob);
            NativeBrainManager.onMobJoin(level, mob);
            RaidSquadService.onMobJoin(level, mob);
            BossEnhancement.onMobJoin(mob, event.loadedFromDisk());
            if (mob instanceof Witch witch) {
                WitchTargeting.install(witch);
            }
        }
    }

    @SubscribeEvent
    public static void onEntityMount(EntityMountEvent event) {
        if (event.isMounting()
                && event.getLevel() instanceof ServerLevel level
                && event.getEntityBeingMounted() instanceof Mob mount
                && mount.level() == level) {
            CompositeControl.onMount(level, mount);
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getEntity() instanceof Mob mob) {
            ActivationEngine.onMobLeave(level, mob);
            ContextService.onEntityLeave(level, mob);
            CompositeControl.onMobLeave(level, mob);
            NativeBrainManager.onMobLeave(level, mob);
            RaidSquadService.onEntityLeave(level, mob);
            LayeredPathService.onMobLeave(mob);
            PathService.onMobLeave(mob);
            SafeMovement.onMobLeave(mob);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Pre event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ContextService.onLevelTick(level);
            LayeredPathService.onLevelTick(level);
            ActivationEngine.onLevelTick(level);
            CompositeControl.onLevelTick(level);
            RaidSquadService.onLevelTick(level);
            RaidRoleService.onLevelTick(level);
            NativeBrainManager.onLevelTick(level);
        }
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ContextService.onLevelUnload(level);
            ActivationEngine.onLevelUnload(level);
            CompositeControl.onLevelUnload(level);
            RaidSquadService.onLevelUnload(level);
            RaidRoleService.onLevelUnload(level);
            NativeBrainManager.onLevelUnload(level);
            ChunkVersions.onLevelUnload(level);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ChunkVersions.onChunkUnload(level, event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ChunkVersions.onServerStopping();
        LayeredPathService.onServerStopping();
    }
}
