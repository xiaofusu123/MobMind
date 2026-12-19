package com.xiaofusu.modmind.gametest;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.xiaofusu.modmind.MobMind;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

final class GameTestSupport {
    private GameTestSupport() {
    }

    static void register(
            RegisterGameTestsEvent event,
            TestData<Holder<TestEnvironmentDefinition>> data,
            String prefix,
            String name,
            Consumer<GameTestHelper> action) {
        Identifier testId = Identifier.fromNamespaceAndPath(MobMind.MODID, name);
        Identifier functionId = Identifier.fromNamespaceAndPath(MobMind.MODID, prefix + "_" + name);
        Consumer<GameTestHelper> wrapped = helper -> {
            forceTestChunks(helper);
            action.accept(helper);
        };
        event.registerTest(testId, new DirectGameTest(functionId, data, wrapped));
    }

    static void forceTestChunks(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        ServerLevel level = helper.getLevel();
        int chunkX = origin.getX() >> 4;
        int chunkZ = origin.getZ() >> 4;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setChunkForced(chunkX + dx, chunkZ + dz, true);
            }
        }
    }

    static void applyTrialMembers(
            TrialSpawnerBlockEntity spawner,
            Set<UUID> members,
            int totalMobsSpawned) {
        TrialSpawnerStateData stateData = spawner.getTrialSpawner().getStateData();
        stateData.apply(new TrialSpawnerStateData.Packed(
                Set.of(),
                members,
                0L,
                0L,
                totalMobsSpawned,
                Optional.empty(),
                Optional.empty()));
    }

    private static final class DirectGameTest extends FunctionGameTestInstance {
        private final Consumer<GameTestHelper> action;

        DirectGameTest(
                Identifier functionId,
                TestData<Holder<TestEnvironmentDefinition>> data,
                Consumer<GameTestHelper> action) {
            super(ResourceKey.create(Registries.TEST_FUNCTION, functionId), data);
            this.action = action;
        }

        @Override
        public void run(GameTestHelper helper) {
            this.action.accept(helper);
        }
    }
}
