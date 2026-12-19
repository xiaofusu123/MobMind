package com.xiaofusu.modmind.gametest;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.MechanicsDriver;
import com.xiaofusu.modmind.ai.MobProfiles;
import com.xiaofusu.modmind.ai.MovementOverlaySupport;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.context.PatrolContextProvider;
import com.xiaofusu.modmind.ai.context.PatrolEventContext;
import com.xiaofusu.modmind.ai.context.TrialMemberContext;
import com.xiaofusu.modmind.ai.context.TrialSpawnerContextProvider;
import com.xiaofusu.modmind.ai.driver.BoidsOverlay;
import com.xiaofusu.modmind.ai.driver.BlazeAttackDriver;
import com.xiaofusu.modmind.ai.driver.BowAttackDriver;
import com.xiaofusu.modmind.ai.driver.CreeperSwellDriver;
import com.xiaofusu.modmind.ai.driver.DrownedTridentDriver;
import com.xiaofusu.modmind.ai.driver.EndermanMeleeDriver;
import com.xiaofusu.modmind.ai.driver.GhastFlightDriver;
import com.xiaofusu.modmind.ai.driver.GuardianBeamDriver;
import com.xiaofusu.modmind.ai.driver.IllusionerCombatDriver;
import com.xiaofusu.modmind.ai.driver.MeleeAttackDriver;
import com.xiaofusu.modmind.ai.driver.PhantomSweepDriver;
import com.xiaofusu.modmind.ai.driver.SpellCastingDriver;
import com.xiaofusu.modmind.ai.driver.WitchDrinkDriver;
import com.xiaofusu.modmind.ai.driver.ZombieLeaderOverlay;
import com.xiaofusu.modmind.ai.driver.ZombieLeaderService;
import com.xiaofusu.modmind.ai.driver.ZombieCombatDriver;
import com.xiaofusu.modmind.ai.goal.WitchHealTargetGoal;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.ai.path.ChunkVersions;
import com.xiaofusu.modmind.ai.path.LayeredPathService;
import com.xiaofusu.modmind.ai.path.PathService;
import com.xiaofusu.modmind.ai.path.PathSnapshot;
import com.xiaofusu.modmind.ai.path.PathSnapshotCache;
import com.xiaofusu.modmind.ai.path.SafeMovement;
import com.xiaofusu.modmind.ai.raid.RaidSquadService;
import com.xiaofusu.modmind.ai.profile.GuardianProfile;
import com.xiaofusu.modmind.ai.profile.EndermanProfile;
import com.xiaofusu.modmind.ai.profile.SpiderProfile;
import com.xiaofusu.modmind.ai.role.RaidRoleKind;
import com.xiaofusu.modmind.ai.role.RaidRoleService;
import com.xiaofusu.modmind.boss.BossEnhancement;
import com.xiaofusu.modmind.boss.BossRules;
import com.xiaofusu.modmind.boss.DragonChoreographer;
import com.xiaofusu.modmind.boss.WitherChoreographer;
import com.xiaofusu.modmind.composite.CompositeControl;
import com.xiaofusu.modmind.nativeai.NativeBrainContext;
import com.xiaofusu.modmind.nativeai.NativeBrainManager;
import com.xiaofusu.modmind.nativeai.NativeBrainProfile;
import com.xiaofusu.modmind.nativeai.NativeBrainProfiles;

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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonStrafePlayerPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhaseManager;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.animal.nautilus.ZombieNautilus;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.Illusioner;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.Bogged;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

/**
 * Second-wave acceptance GameTests for MobMind. Every test builds its own
 * elevated arena in the same chunk column as the test structure, so the
 * vanilla test harness can load it while other concurrently running tests
 * (which live at ground level) cannot influence nearest-player or entity
 * queries.
 */
public final class MobMindAcceptanceGameTests {
    // Each player-bearing test gets its own vertical slot at least 40 blocks
    // away from every other slot. Driver tests without a mock player are
    // opted out of ActivationEngine and use separate vertical layers (8 blocks
    // apart) so concurrently running GameTests cannot share blocks.
    private static final int SAFETY_Y = 8;
    private static final int PATH_Y = 16;
    private static final int CREATIVE_Y = 24;
    private static final int MELEE_Y = 32;
    private static final int SPEAR_Y = 40;
    private static final int BOW_Y = 48;
    private static final int TRIDENT_Y = 56;
    private static final int EVOKER_Y = 64;
    private static final int ILLUSIONER_Y = 72;
    private static final int DETAIL_Y = 80;
    private static final int GUARDIAN_BEAM_Y = 86;
    private static final int GUARDIAN_WATER_Y = 94;
    private static final int CREEPER_Y = 102;
    private static final int PHANTOM_Y = 110;
    private static final int FLAG_Y = 120;
    private static final int COMPOSITE_Y = 126;
    private static final int EVENT_Y = 134;
    private static final int SPIDER_Y = 142;
    private static final int ENDERMAN_Y = 150;
    private static final int SNAPSHOT_Y = 160;
    private static final int OVERLAY_Y = 200;
    private static final int BLAZE_Y = 216;
    private static final int GHAST_Y = 226;
    private static final int RAVAGER_MOVE_Y = 232;
    private static final int BOIDS_Y = 240;
    private static final int WITCH_Y = 280;
    private static final int RAID_Y = 320;
    private static final int NATIVE_Y = 360;
    private static final int SQUAD_Y = 0;
    private static final int VILLAGE_Y = 40;
    private static final int PIT_Y = 168;
    private static final int LAYERED_BUDGET_Y = 176;
    private static final int LAYERED_Y = 184;
    private static final int LAYERED_SNAPSHOT_Y = 192;
    private static final int WITCH_FOLLOW_Y = 80;
    private static final int LONG_CHASE_Y = 120;
    private static final int RAID_APPROACH_Y = 200;
    private static final int BOSS_Y = 300;
    private static final int DRAGON_BOSS_Y = 340;

    private MobMindAcceptanceGameTests() {
    }

    public static void register(
            RegisterGameTestsEvent event,
            TestData<Holder<TestEnvironmentDefinition>> data,
            TestData<Holder<TestEnvironmentDefinition>> optimizationData) {
        registerTest(event, data, "base_detail_layers", MobMindAcceptanceGameTests::baseDetailLayers);
        registerTest(event, data, "base_flag_guard_and_cleanup", MobMindAcceptanceGameTests::baseFlagGuardAndCleanup);
        registerTest(event, data, "base_target_snapshot_restore", MobMindAcceptanceGameTests::baseTargetSnapshotRestore);
        registerTest(event, data, "base_creative_target_clearing", MobMindAcceptanceGameTests::baseCreativeTargetClearing);
        registerTest(event, data, "base_move_control_overlay", MobMindAcceptanceGameTests::baseMoveControlOverlay);
        registerTest(event, data, "base_overlay_safety_gates", MobMindAcceptanceGameTests::baseOverlaySafetyGates);
        registerTest(event, data, "base_boids_and_leader_overlay", MobMindAcceptanceGameTests::baseBoidsAndLeaderOverlay);
        registerTest(event, data, "base_path_service_backoff", MobMindAcceptanceGameTests::basePathServiceBackoff);
        registerTest(event, data, "zombie_melee_cooldown", MobMindAcceptanceGameTests::zombieMeleeCooldown);
        registerTest(event, data, "zombie_spear_weapon_switch", MobMindAcceptanceGameTests::zombieSpearWeaponSwitch);
        registerTest(event, data, "skeleton_bow_cycle", MobMindAcceptanceGameTests::skeletonBowCycle);
        registerTest(event, data, "drowned_trident_cycle", MobMindAcceptanceGameTests::drownedTridentCycle);
        registerTest(event, data, "witch_heal_and_drink", MobMindAcceptanceGameTests::witchHealAndDrink);
        registerTest(event, data, "evoker_spell_casting_driver", MobMindAcceptanceGameTests::evokerSpellCastingDriver);
        registerTest(event, data, "illusioner_cast_preempts_bow", MobMindAcceptanceGameTests::illusionerCastPreemptsBow);
        registerTest(event, data, "raid_role_group", MobMindAcceptanceGameTests::raidRoleGroup);
        registerTest(event, optimizationData, "raid_squad_decoupled_targets",
                MobMindAcceptanceGameTests::raidSquadDecoupledTargets);
        registerTest(event, optimizationData, "raid_village_shared_route",
                MobMindAcceptanceGameTests::raidVillageSharedRoute);
        registerTest(event, optimizationData, "safe_movement_returnability",
                MobMindAcceptanceGameTests::safeMovementReturnability);
        registerTest(event, optimizationData, "layered_path_async_basic",
                MobMindAcceptanceGameTests::layeredPathAsyncBasic);
        registerTest(event, optimizationData, "layered_snapshot_version",
                MobMindAcceptanceGameTests::layeredSnapshotVersion);
        registerTest(event, optimizationData, "raid_witch_follow_swiftness",
                MobMindAcceptanceGameTests::raidWitchFollowSwiftness);
        registerTest(event, optimizationData, "safe_movement_long_chase",
                MobMindAcceptanceGameTests::safeMovementLongChase);
        registerTest(event, optimizationData, "raid_outside_village_approach",
                MobMindAcceptanceGameTests::raidOutsideVillageApproach);
        registerTest(event, data, "spider_light_gate", MobMindAcceptanceGameTests::spiderLightGate);
        registerTest(event, data, "guardian_beam_state_machine", MobMindAcceptanceGameTests::guardianBeamStateMachine);
        registerTest(event, data, "guardian_water_gate", MobMindAcceptanceGameTests::guardianWaterGate);
        registerTest(event, data, "creeper_swell_driver", MobMindAcceptanceGameTests::creeperSwellDriver);
        registerTest(event, data, "phantom_sweep_cat_and_phase", MobMindAcceptanceGameTests::phantomSweepCatAndPhase);
        registerTest(event, data, "native_readonly_adapters", MobMindAcceptanceGameTests::nativeReadonlyAdapters);
        registerTest(event, data, "composite_navigation_and_nautilus_brain",
                MobMindAcceptanceGameTests::compositeNavigationAndNautilusBrain);
        registerTest(event, data, "event_providers_cleanup", MobMindAcceptanceGameTests::eventProvidersCleanup);
        registerTest(event, data, "enderman_melee_and_target_state",
                MobMindAcceptanceGameTests::endermanMeleeAndTargetState);
        registerTest(event, data, "blaze_attack_pattern", MobMindAcceptanceGameTests::blazeAttackPattern);
        registerTest(event, data, "ghast_flight_driver", MobMindAcceptanceGameTests::ghastFlightDriver);
        registerTest(event, data, "composite_ravager_rider_moves",
                MobMindAcceptanceGameTests::compositeRavagerRiderMoves);
        registerTest(event, data, "boss_enhancement_and_wither",
                MobMindAcceptanceGameTests::bossEnhancementAndWither);
        registerTest(event, data, "dragon_boss_choreography",
                MobMindAcceptanceGameTests::dragonBossChoreography);
    }

    private static void registerTest(
            RegisterGameTestsEvent event,
            TestData<Holder<TestEnvironmentDefinition>> data,
            String name,
            Consumer<GameTestHelper> action) {
        Identifier testId = Identifier.fromNamespaceAndPath(MobMind.MODID, name);
        Identifier functionId = Identifier.fromNamespaceAndPath(MobMind.MODID, "accept_" + name);
        Consumer<GameTestHelper> wrapped = helper -> {
            MobMindGameTests.forceTestChunks(helper);
            action.accept(helper);
        };
        event.registerTest(testId, new DirectGameTest(functionId, data, wrapped));
    }

    private static void fillFloor(
            GameTestHelper helper,
            int baseY,
            int minX,
            int maxX,
            int minZ,
            int maxZ) {
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                helper.setBlock(new BlockPos(x, baseY, z), Blocks.STONE);
            }
        }
    }

    private static void fillSolid(
            GameTestHelper helper,
            int minY,
            int maxY,
            int minX,
            int maxX,
            int minZ,
            int maxZ) {
        for (int y = minY; y <= maxY; y++) {
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
            }
        }
    }

    private static Vec3 at(int baseY, double x, double y, double z) {
        return new Vec3(x, baseY + y, z);
    }

    private static Zombie spawnZombie(GameTestHelper helper, int baseY, double x, double z) {
        return helper.spawn(EntityType.ZOMBIE, at(baseY, x, 1.0D, z), null);
    }

    private static ArmorStand spawnTarget(GameTestHelper helper, int baseY, double x, double z) {
        ArmorStand target = helper.spawn(EntityType.ARMOR_STAND, at(baseY, x, 1.0D, z), null);
        target.setNoGravity(true);
        target.setInvulnerable(true);
        return target;
    }

    private static ArmorStand spawnVulnerableTarget(GameTestHelper helper, int baseY, double x, double z) {
        ArmorStand target = helper.spawn(EntityType.ARMOR_STAND, at(baseY, x, 1.0D, z), null);
        target.setNoGravity(true);
        return target;
    }

    private static void disableGoals(Mob mob) {
        mob.goalSelector.removeAllGoals(candidate -> true);
        mob.targetSelector.removeAllGoals(candidate -> true);
    }

    /**
     * Driver tests do not need activation; remove their mobs from the
     * ActivationEngine candidate set so a concurrently running test's mock
     * player can never take them over.
     */
    private static void optOutOfActivation(GameTestHelper helper, Mob... mobs) {
        for (Mob mob : mobs) {
            ActivationEngine.onMobLeave(helper.getLevel(), mob);
        }
    }

    private static void teleport(GameTestHelper helper, Entity entity, int baseY, double x, double y, double z) {
        Vec3 position = helper.absoluteVec(at(baseY, x, y, z));
        entity.setPos(position.x, position.y, position.z);
    }

    @SuppressWarnings("removal")
    private static ServerPlayer spawnPlayer(
            GameTestHelper helper,
            int baseY,
            double x,
            double y,
            double z) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        movePlayer(helper, player, baseY, x, y, z);
        return player;
    }

    private static void movePlayer(
            GameTestHelper helper,
            ServerPlayer player,
            int baseY,
            double x,
            double y,
            double z) {
        Vec3 position = helper.absoluteVec(at(baseY, x, y, z));
        player.setPos(position.x, position.y, position.z);
    }

    private static void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
    }

    private static boolean flagsDisabled(Zombie zombie) {
        EnumSet<Goal.Flag> disabled = zombie.goalSelector.disabledFlags;
        return disabled.contains(Goal.Flag.MOVE)
                && disabled.contains(Goal.Flag.LOOK)
                && disabled.contains(Goal.Flag.JUMP);
    }

    private static void baseDetailLayers(GameTestHelper helper) {
        fillFloor(helper, DETAIL_Y, -2, 8, -2, 2);
        Zombie zombie = spawnZombie(helper, DETAIL_Y, 0.5D, 0.5D);
        ArmorStand target = spawnTarget(helper, DETAIL_Y, 1.5D, 0.5D);
        zombie.setTarget(target);
        ServerPlayer player = spawnPlayer(helper, DETAIL_Y, 20.0D, 1.0D, 0.5D);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ActivationEngine.isActive(zombie),
                            "20 blocks from the player must stay inside the 32 block activation radius");
                    helper.assertFalse(
                            ActivationEngine.isFullDetail(zombie),
                            "20 blocks from the player must be the degraded detail layer");
                })
                .thenExecute(() -> movePlayer(helper, player, DETAIL_Y, 3.0D, 1.0D, 0.5D))
                .thenIdle(4)
                .thenExecute(() -> helper.assertTrue(
                        ActivationEngine.isFullDetail(zombie),
                        "Within the 16 block full detail radius must report full detail"))
                .thenExecute(() -> movePlayer(helper, player, DETAIL_Y, 42.0D, 1.0D, 0.5D))
                .thenIdle(4)
                .thenExecute(() -> helper.assertFalse(
                        ActivationEngine.isActive(zombie),
                        "Beyond the 32 block activation radius plus hysteresis the Brain must release"))
                .thenExecute(() -> movePlayer(helper, player, DETAIL_Y, 3.0D, 1.0D, 0.5D))
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ActivationEngine.isActive(zombie),
                            "Returning inside the activation radius must reactivate the Brain");
                    helper.assertTrue(
                            ActivationEngine.isFullDetail(zombie),
                            "Returning inside the full radius must restore full detail");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void baseFlagGuardAndCleanup(GameTestHelper helper) {
        fillFloor(helper, FLAG_Y, -2, 4, -2, 2);
        Zombie zombie = spawnZombie(helper, FLAG_Y, 0.5D, 0.5D);
        ArmorStand target = spawnTarget(helper, FLAG_Y, 1.5D, 0.5D);
        zombie.setTarget(target);
        ServerPlayer player = spawnPlayer(helper, FLAG_Y, 2.0D, 1.0D, 0.5D);
        boolean[] sampling = new boolean[1];
        int[] samples = new int[1];
        int[] disabledSamples = new int[1];
        helper.onEachTick(() -> {
            if (sampling[0]) {
                samples[0]++;
                if (flagsDisabled(zombie)) {
                    disabledSamples[0]++;
                }
            }
        });

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(ActivationEngine.isActive(zombie), "Zombie must be active");
                })
                .thenExecute(() -> {
                    // Simulate Mob.updateControlFlags() re-enabling the flags.
                    zombie.goalSelector.enableControlFlag(Goal.Flag.MOVE);
                    zombie.goalSelector.enableControlFlag(Goal.Flag.LOOK);
                    zombie.goalSelector.enableControlFlag(Goal.Flag.JUMP);
                    sampling[0] = true;
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(ActivationEngine.isActive(zombie), "Zombie must stay active");
                    helper.assertTrue(
                            samples[0] >= 5 && disabledSamples[0] >= 4,
                            "The per-tick flag guard must re-disable the flags before the next AI tick "
                                    + "(disabled samples " + disabledSamples[0] + "/" + samples[0] + ")");
                })
                .thenExecute(() -> ActivationEngine.onMobLeave(helper.getLevel(), zombie))
                .thenExecute(() -> {
                    helper.assertFalse(ActivationEngine.isActive(zombie), "Release must drop the active agent");
                    helper.assertFalse(
                            zombie.goalSelector.disabledFlags.contains(Goal.Flag.MOVE)
                                    || zombie.goalSelector.disabledFlags.contains(Goal.Flag.LOOK)
                                    || zombie.goalSelector.disabledFlags.contains(Goal.Flag.JUMP),
                            "Release must restore the pre-takeover flags");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static final class ClearTargetGoal extends Goal {
        private final Zombie zombie;
        boolean started;
        int stops;

        ClearTargetGoal(Zombie zombie) {
            this.zombie = zombie;
            this.setFlags(EnumSet.of(Goal.Flag.MOVE));
        }

        @Override
        public boolean canUse() {
            return this.zombie.getTarget() != null;
        }

        @Override
        public void start() {
            this.started = true;
        }

        @Override
        public void stop() {
            this.stops++;
            this.zombie.setTarget(null);
        }
    }

    private static void baseTargetSnapshotRestore(GameTestHelper helper) {
        fillFloor(helper, SNAPSHOT_Y, -2, 4, -2, 2);
        Zombie zombie = spawnZombie(helper, SNAPSHOT_Y, 0.5D, 0.5D);
        ArmorStand target = spawnTarget(helper, SNAPSHOT_Y, 1.5D, 0.5D);
        ClearTargetGoal goal = new ClearTargetGoal(zombie);
        zombie.goalSelector.removeAllGoals(candidate -> true);
        zombie.targetSelector.removeAllGoals(candidate -> true);
        zombie.goalSelector.addGoal(0, goal);
        zombie.setTarget(target);
        ServerPlayer[] playerRef = new ServerPlayer[1];

        // No player nearby yet: the vanilla GoalSelector must start the custom
        // control goal, whose stop() will clear the target during takeover.
        helper.startSequence()
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertTrue(goal.started, "Custom control goal must be running before takeover");
                    helper.assertTrue(zombie.getTarget() == target, "Target must be present before takeover");
                    helper.assertFalse(ActivationEngine.isActive(zombie), "No player means no takeover");
                })
                .thenExecute(() -> playerRef[0] = spawnPlayer(helper, SNAPSHOT_Y, 2.0D, 1.0D, 0.5D))
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(ActivationEngine.isActive(zombie), "Player arrival must activate the Brain");
                    helper.assertTrue(
                            goal.stops > 0,
                            "Takeover must have stopped the old MOVE goal and cleared the target");
                    helper.assertTrue(
                            zombie.getTarget() == target,
                            "Brain host start must restore the snapshot target after the old goal stop()");
                    zombie.goalSelector.removeAllGoals(candidate -> candidate == goal);
                })
                .thenExecute(() -> removePlayer(helper, playerRef[0]))
                .thenSucceed();
    }

    private static void baseCreativeTargetClearing(GameTestHelper helper) {
        int baseY = CREATIVE_Y;
        fillFloor(helper, baseY, -2, 2, -2, 2);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        net.minecraft.world.entity.player.Player player =
                helper.makeMockPlayer(GameType.CREATIVE);
        zombie.setTarget(player);

        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertFalse(
                            ActivationEngine.isActive(zombie),
                            "A creative player target is never a valid Brain target");
                    helper.assertTrue(
                            zombie.getTarget() == null,
                            "The invalid creative player target must be cleared");
                })
                .thenSucceed();
    }

    private static void baseMoveControlOverlay(GameTestHelper helper) {
        fillFloor(helper, OVERLAY_Y, -2, 4, -2, 2);
        Zombie zombie = spawnZombie(helper, OVERLAY_Y, 0.5D, 0.5D);
        ArmorStand target = spawnTarget(helper, OVERLAY_Y, 1.5D, 0.5D);
        zombie.setTarget(target);
        MoveControl original = zombie.moveControl;
        ServerPlayer player = spawnPlayer(helper, OVERLAY_Y, 2.5D, 1.0D, 0.5D);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(ActivationEngine.isActive(zombie), "Zombie must be active");
                    helper.assertTrue(
                            zombie.moveControl != original,
                            "Adult zombie Brain must install the overlay MoveControl wrapper");
                    helper.assertTrue(
                            zombie.moveControl.getClass().getName().endsWith("OverlayMoveControl"),
                            "Installed wrapper must be MobMind's OverlayMoveControl");
                })
                .thenExecute(() -> ActivationEngine.onMobLeave(helper.getLevel(), zombie))
                .thenExecute(() -> {
                    helper.assertTrue(zombie.moveControl == original, "Release must restore the original MoveControl");
                    helper.assertFalse(flagsDisabled(zombie), "Release must restore the flags");
                    MoveControl custom = new MoveControl(zombie) {
                    };
                    zombie.moveControl = custom;
                    ActivationEngine.onMobJoin(helper.getLevel(), zombie);
                })
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(ActivationEngine.isActive(zombie), "Re-joined zombie must activate again");
                    helper.assertTrue(
                            zombie.moveControl.getClass() != MoveControl.class,
                            "Custom MoveControl subclass must remain installed");
                })
                .thenExecute(() -> {
                    ActivationEngine.onMobLeave(helper.getLevel(), zombie);
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void baseOverlaySafetyGates(GameTestHelper helper) {
        int baseY = SAFETY_Y;
        fillFloor(helper, baseY, -2, 3, -2, 2);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        optOutOfActivation(helper, zombie);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE));

        helper.assertTrue(MovementOverlaySupport.canApply(zombie), "A normal grounded zombie may receive overlays");

        zombie.setNoAi(true);
        helper.assertFalse(MovementOverlaySupport.canApply(zombie), "NoAI mobs must not receive overlays");
        zombie.setNoAi(false);

        zombie.startUsingItem(net.minecraft.world.InteractionHand.MAIN_HAND);
        helper.assertTrue(zombie.isUsingItem(), "Test setup must mark the zombie as using an item");
        helper.assertFalse(MovementOverlaySupport.canApply(zombie), "Item use (attack freeze) must block overlays");
        zombie.stopUsingItem();

        zombie.setDeltaMovement(0.3D, 0.0D, 0.0D);
        helper.assertFalse(MovementOverlaySupport.canApply(zombie), "Speeds above the overlay ceiling must block");
        zombie.setDeltaMovement(Vec3.ZERO);

        helper.assertTrue(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.02D),
                "A safe bounded push on supported ground must succeed");
        helper.assertTrue(
                zombie.getDeltaMovement().x > 0.019D && zombie.getDeltaMovement().x <= 0.25D,
                "Applied push must be bounded and in the requested direction");
        zombie.setDeltaMovement(Vec3.ZERO);

        helper.assertFalse(MovementOverlaySupport.applyHorizontalPush(zombie, 0.0D, 0.0D, 0.02D), "Zero direction");
        helper.assertFalse(MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.0D), "Zero strength");

        zombie.setDeltaMovement(0.24D, 0.0D, 0.0D);
        helper.assertFalse(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.05D),
                "A push that would exceed MAX_SPEED must be rejected");
        zombie.setDeltaMovement(Vec3.ZERO);

        BlockPos destinationFeet = new BlockPos(1, baseY + 1, 0);
        helper.setBlock(destinationFeet, Blocks.STONE);
        helper.assertFalse(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.2D),
                "A push whose predicted bounding box collides must be rejected");
        helper.setBlock(destinationFeet, Blocks.AIR);

        helper.setBlock(new BlockPos(1, baseY, 0), Blocks.AIR);
        helper.assertFalse(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.2D),
                "A push over unsupported air must be rejected");
        helper.setBlock(new BlockPos(1, baseY, 0), Blocks.STONE);

        helper.setBlock(destinationFeet, Blocks.FIRE);
        helper.assertFalse(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.2D),
                "A push into fire must be rejected");
        helper.setBlock(destinationFeet, Blocks.AIR);

        helper.setBlock(destinationFeet, Blocks.WATER);
        helper.assertFalse(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.2D),
                "A push into fluid must be rejected");
        helper.setBlock(destinationFeet, Blocks.AIR);

        helper.assertTrue(
                MovementOverlaySupport.applyHorizontalPush(zombie, 1.0D, 0.0D, 0.2D),
                "The same push must succeed again once the destination is clear and supported");
        helper.succeed();
    }

    private static void baseBoidsAndLeaderOverlay(GameTestHelper helper) {
        fillFloor(helper, BOIDS_Y, -2, 30, -2, 5);
        Zombie first = spawnZombie(helper, BOIDS_Y, 0.5D, 0.5D);
        Zombie second = spawnZombie(helper, BOIDS_Y, 1.5D, 0.5D);
        Zombie third = spawnZombie(helper, BOIDS_Y, 2.5D, 0.5D);
        ArmorStand target = spawnTarget(helper, BOIDS_Y, 1.5D, 3.5D);
        first.setTarget(target);
        second.setTarget(target);
        third.setTarget(target);
        ServerPlayer player = spawnPlayer(helper, BOIDS_Y, 2.0D, 1.0D, 0.5D);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ActivationEngine.isActive(first)
                                    && ActivationEngine.isActive(second)
                                    && ActivationEngine.isActive(third),
                            "All close zombies must be active for the Boids snapshot");
                    first.setDeltaMovement(Vec3.ZERO);
                    second.setDeltaMovement(Vec3.ZERO);
                    new BoidsOverlay().apply(first);
                    helper.assertTrue(
                            first.getDeltaMovement().horizontalDistanceSqr() > 1.0E-7D,
                            "Active adult zombies within 3 blocks must receive a Boids separation push");
                    helper.assertTrue(
                            first.getDeltaMovement().horizontalDistanceSqr() <= MovementOverlaySupport.MAX_SPEED_SQ,
                            "Boids push must respect the overlay speed ceiling");
                })
                .thenExecute(() -> {
                    // center zombie with one symmetric neighbor on each side
                    teleport(helper, first, BOIDS_Y, 0.5D, 1.0D, 0.5D);
                    teleport(helper, second, BOIDS_Y, 1.5D, 1.0D, 0.5D);
                    teleport(helper, third, BOIDS_Y, 2.5D, 1.0D, 0.5D);
                    first.setDeltaMovement(Vec3.ZERO);
                    second.setDeltaMovement(Vec3.ZERO);
                    third.setDeltaMovement(Vec3.ZERO);
                    int previousCap = MobMindConfig.BOIDS_MAX_NEIGHBORS.getAsInt();
                    try {
                        MobMindConfig.BOIDS_MAX_NEIGHBORS.set(1);
                        new BoidsOverlay().apply(second);
                        helper.assertTrue(
                                second.getDeltaMovement().horizontalDistanceSqr() > 1.0E-9D,
                                "With one neighbor slot the centered zombie must be pushed");
                        MobMindConfig.BOIDS_MAX_NEIGHBORS.set(2);
                        second.setDeltaMovement(Vec3.ZERO);
                        new BoidsOverlay().apply(second);
                        helper.assertTrue(
                                second.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                                "With two symmetric neighbors the bounded neighbor sum must cancel");
                    } finally {
                        MobMindConfig.BOIDS_MAX_NEIGHBORS.set(previousCap);
                    }
                })
                .thenExecute(() -> {
                    boolean previous = MobMindConfig.ENABLE_ZOMBIE_BOIDS.getAsBoolean();
                    try {
                        MobMindConfig.ENABLE_ZOMBIE_BOIDS.set(false);
                        first.setDeltaMovement(Vec3.ZERO);
                        new BoidsOverlay().apply(first);
                        helper.assertTrue(
                                first.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                                "Disabled zombie Boids must not change velocity");
                    } finally {
                        MobMindConfig.ENABLE_ZOMBIE_BOIDS.set(previous);
                    }
                })
                .thenExecute(() -> {
                    // Leader-follow test group: no goals, so positions are deterministic.
                    Zombie member = spawnZombie(helper, BOIDS_Y, 0.5D, 3.5D);
                    Zombie leader = spawnZombie(helper, BOIDS_Y, 12.5D, 3.5D);
                    member.goalSelector.removeAllGoals(candidate -> true);
                    member.targetSelector.removeAllGoals(candidate -> true);
                    leader.goalSelector.removeAllGoals(candidate -> true);
                    leader.targetSelector.removeAllGoals(candidate -> true);
                    leader.getAttribute(Attributes.MAX_HEALTH).addTransientModifier(new AttributeModifier(
                            ZombieLeaderService.LEADER_ZOMBIE_BONUS_ID,
                            1.0D,
                            AttributeModifier.Operation.ADD_VALUE));
                    movePlayer(helper, player, BOIDS_Y, 6.5D, 1.0D, 3.5D);

                    helper.assertTrue(ZombieLeaderService.isLeader(leader), "Modifier must identify the leader");
                    helper.assertTrue(
                            ZombieLeaderService.isEligibleLeader(leader),
                            "An adult zombie with the vanilla leader modifier in the full layer is eligible");
                    helper.assertTrue(
                            ZombieLeaderService.findLeader(member, ZombieLeaderService.joinRadius()) == leader,
                            "A leader 12 blocks away must be found inside the 16 block join radius");

                    ZombieLeaderOverlay overlay = new ZombieLeaderOverlay();
                    member.setDeltaMovement(Vec3.ZERO);
                    overlay.apply(member);
                    helper.assertTrue(
                            member.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                            "A leader inside 16 blocks must be acquired without pulling");

                    // 18 blocks: still inside the 24 block leave radius, outside the pull start.
                    leader.setPos(helper.absolutePos(new BlockPos(18, BOIDS_Y + 1, 3)).getX() + 0.5D,
                            leader.getY(),
                            helper.absolutePos(new BlockPos(18, BOIDS_Y + 1, 3)).getZ() + 0.5D);
                    movePlayer(helper, player, BOIDS_Y, 9.5D, 1.0D, 3.5D);
                    member.setDeltaMovement(Vec3.ZERO);
                    overlay.apply(member);
                    helper.assertTrue(
                            member.getDeltaMovement().x > 1.0E-5D,
                            "An acquired leader beyond 16 blocks must pull the member toward it");
                    helper.assertTrue(
                            Math.abs(member.getDeltaMovement().z) < 1.0E-6D,
                            "Leader pull must be horizontal along the leader direction");

                    // 26 blocks: beyond the 24 block leave radius; the 20-tick search cooldown
                    // keeps the overlay from immediately re-acquiring a leader.
                    leader.setPos(helper.absolutePos(new BlockPos(26, BOIDS_Y + 1, 3)).getX() + 0.5D,
                            leader.getY(),
                            helper.absolutePos(new BlockPos(26, BOIDS_Y + 1, 3)).getZ() + 0.5D);
                    movePlayer(helper, player, BOIDS_Y, 13.5D, 1.0D, 3.5D);
                    member.setDeltaMovement(Vec3.ZERO);
                    overlay.apply(member);
                    helper.assertTrue(
                            member.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                            "A leader beyond the 24 block leave radius must be dropped without an immediate re-search");
                    helper.assertTrue(
                            ZombieLeaderService.findLeader(member, ZombieLeaderService.joinRadius()) == null,
                            "A leader 26 blocks away must be outside the join radius");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void basePathServiceBackoff(GameTestHelper helper) {
        int baseY = PATH_Y;
        fillFloor(helper, baseY, -3, 6, -3, 3);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        optOutOfActivation(helper, zombie);
        zombie.goalSelector.removeAllGoals(candidate -> true);
        zombie.targetSelector.removeAllGoals(candidate -> true);

        // Sealed 1x1 cell with a roof: the path needs to be unreachable.
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) {
                    continue;
                }
                helper.setBlock(new BlockPos(x, baseY + 1, z), Blocks.STONE);
            }
        }
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                if (x == 0 && z == 0) {
                    continue;
                }
                helper.setBlock(new BlockPos(x, baseY + 2, z), Blocks.STONE);
            }
        }
        for (int y = 3; y <= 3; y++) {
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.STONE);
                }
            }
        }

        Vec3 destination = helper.absoluteVec(at(baseY, 5.5D, 1.0D, 0.5D));
        UUID firstTarget = UUID.randomUUID();
        UUID otherTarget = UUID.randomUUID();

        PathService.Result failed = PathService.requestNative(
                zombie, destination.x, destination.y, destination.z, 0, firstTarget);
        helper.assertTrue(
                failed.status() == PathService.Status.UNREACHABLE,
                "The sealed cell must report UNREACHABLE, got " + failed.status());
        helper.assertFalse(PathService.ready(zombie, firstTarget), "Failure must start the 20 tick backoff");
        helper.assertTrue(
                PathService.ready(zombie, otherTarget),
                "A different target identity must reset readiness immediately");
        PathService.Result cancelled = PathService.requestNative(
                zombie, destination.x, destination.y, destination.z, 0, firstTarget);
        helper.assertTrue(
                cancelled.status() == PathService.Status.CANCELLED,
                "A request inside the backoff window must be CANCELLED, got " + cancelled.status());

        helper.startSequence()
                .thenIdle(22)
                .thenExecute(() -> {
                    helper.assertTrue(PathService.ready(zombie, firstTarget), "20 tick backoff must have elapsed");
                    PathService.Result secondFailure = PathService.requestNative(
                            zombie, destination.x, destination.y, destination.z, 0, firstTarget);
                    helper.assertTrue(
                            secondFailure.status() == PathService.Status.UNREACHABLE,
                            "A second failure must still be UNREACHABLE, got " + secondFailure.status()
                                    + " at " + zombie.position()
                                    + " target " + destination);
                    helper.assertFalse(
                            PathService.ready(zombie, firstTarget),
                            "The second failure must apply the 40 tick backoff");
                })
                .thenIdle(22)
                .thenExecute(() -> helper.assertFalse(
                        PathService.ready(zombie, firstTarget),
                        "22 ticks after the second failure must still be inside the 40 tick backoff"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(
                            PathService.ready(zombie, firstTarget),
                            "The 40 tick backoff must have elapsed after 42 ticks");
                    helper.succeed();
                });
    }

    private static void zombieMeleeCooldown(GameTestHelper helper) {
        int baseY = MELEE_Y;
        fillFloor(helper, baseY, -2, 4, -2, 2);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        Zombie target = spawnZombie(helper, baseY, 1.5D, 0.5D);
        target.setNoAi(true);
        target.getAttribute(Attributes.ARMOR).setBaseValue(0.0D);
        target.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 400, 0));
        optOutOfActivation(helper, zombie, target);
        disableGoals(zombie);
        zombie.setTarget(target);

        MeleeAttackDriver driver = new MeleeAttackDriver(
                zombie,
                1.0D,
                true,
                MeleeAttackDriver.AggressiveStyle.ZOMBIE_ARM);
        driver.start();
        int[] driverTicks = new int[1];
        int[] damageTick = new int[] {-1};
        helper.onEachTick(() -> {
            driverTicks[0]++;
            driver.tick();
            if (damageTick[0] < 0 && target.getHealth() < target.getMaxHealth()) {
                damageTick[0] = driverTicks[0];
            }
        });

        helper.startSequence()
                .thenIdle(15)
                .thenExecute(() -> helper.assertTrue(
                        damageTick[0] < 0,
                        "A fresh melee driver must not attack in the first 15 ticks"))
                .thenIdle(12)
                .thenExecute(() -> {
                    helper.assertTrue(
                            damageTick[0] >= 20,
                            "The first melee attack must respect the 20 tick conservative cooldown, got tick "
                                    + damageTick[0]);
                    helper.assertTrue(
                            damageTick[0] <= 26,
                            "The first melee attack should happen shortly after the cooldown, got tick "
                                    + damageTick[0]);
                    helper.assertTrue(
                            target.getHealth() < target.getMaxHealth(),
                            "The target must actually be damaged by the melee driver");
                })
                .thenSucceed();
    }

    private static void zombieSpearWeaponSwitch(GameTestHelper helper) {
        int baseY = SPEAR_Y;
        fillFloor(helper, baseY, -2, 6, -2, 2);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        optOutOfActivation(helper, zombie);
        ArmorStand target = spawnTarget(helper, baseY, 3.5D, 0.5D);
        disableGoals(zombie);
        zombie.setTarget(target);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SPEAR));

        ZombieCombatDriver driver = new ZombieCombatDriver(zombie, 1.0D);
        driver.start();
        helper.onEachTick(driver::tick);

        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> helper.assertTrue(
                        zombie.isUsingItem(),
                        "A kinetic main-hand weapon must select the spear driver and start charging"))
                .thenExecute(() -> zombie.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY))
                .thenIdle(3)
                .thenExecute(() -> helper.assertFalse(
                        zombie.isUsingItem(),
                        "Removing the kinetic weapon must switch to the melee driver and stop spear use"))
                .thenExecute(() -> zombie.setItemSlot(
                        EquipmentSlot.MAINHAND,
                        new ItemStack(Items.IRON_SPEAR)))
                .thenIdle(4)
                .thenExecute(() -> helper.assertTrue(
                        zombie.isUsingItem(),
                        "Re-equipping the spear must switch back to the spear driver"))
                .thenSucceed();
    }

    private static void skeletonBowCycle(GameTestHelper helper) {
        int baseY = BOW_Y;
        fillFloor(helper, baseY, -2, 14, -2, 2);
        Skeleton skeleton = helper.spawn(EntityType.SKELETON, at(baseY, 0.5D, 1.0D, 0.5D), null);
        Bogged bogged = helper.spawn(EntityType.BOGGED, at(baseY, 8.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, skeleton, bogged);
        skeleton.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        bogged.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        disableGoals(skeleton);
        disableGoals(bogged);
        ArmorStand skeletonTarget = spawnTarget(helper, baseY, 3.5D, 0.5D);
        ArmorStand boggedTarget = spawnTarget(helper, baseY, 11.5D, 0.5D);
        skeleton.setTarget(skeletonTarget);
        bogged.setTarget(boggedTarget);

        BowAttackDriver skeletonDriver = new BowAttackDriver(skeleton);
        BowAttackDriver boggedDriver = new BowAttackDriver(bogged);
        skeletonDriver.start();
        boggedDriver.start();

        int[] skeletonTicks = new int[1];
        int[] boggedTicks = new int[1];
        int[] skeletonStart = new int[] {-1};
        int[] skeletonStop = new int[] {-1};
        int[] boggedStart = new int[] {-1};
        int[] boggedStop = new int[] {-1};
        boolean[] skeletonUsing = new boolean[1];
        boolean[] boggedUsing = new boolean[1];
        helper.onEachTick(() -> {
            skeletonTicks[0]++;
            skeletonDriver.tick();
            boolean using = skeleton.isUsingItem();
            if (using && !skeletonUsing[0] && skeletonStart[0] < 0) {
                skeletonStart[0] = skeletonTicks[0];
            }
            if (!using && skeletonUsing[0] && skeletonStop[0] < 0) {
                skeletonStop[0] = skeletonTicks[0];
            }
            skeletonUsing[0] = using;

            boggedTicks[0]++;
            boggedDriver.tick();
            using = bogged.isUsingItem();
            if (using && !boggedUsing[0] && boggedStart[0] < 0) {
                boggedStart[0] = boggedTicks[0];
            }
            if (!using && boggedUsing[0] && boggedStop[0] < 0) {
                boggedStop[0] = boggedTicks[0];
            }
            boggedUsing[0] = using;
        });

        Difficulty difficulty = helper.getLevel().getDifficulty();
        int skeletonInterval = difficulty == Difficulty.HARD
                ? skeleton.getHardAttackInterval()
                : skeleton.getAttackInterval();
        int boggedInterval = difficulty == Difficulty.HARD
                ? bogged.getHardAttackInterval()
                : bogged.getAttackInterval();

        helper.startSequence()
                .thenIdle(105)
                .thenExecute(() -> {
                    helper.assertTrue(
                            skeletonStart[0] == skeletonInterval,
                            "Skeleton " + difficulty + " must start drawing after exactly " + skeletonInterval
                                    + " driver ticks, got " + skeletonStart[0]);
                    helper.assertTrue(
                            skeletonStop[0] == skeletonInterval + 20,
                            "Skeleton draw must last 20 ticks, got " + skeletonStart[0] + ".." + skeletonStop[0]);
                    helper.assertTrue(
                            boggedStart[0] == boggedInterval,
                            "Bogged " + difficulty + " must use the entity-specific interval " + boggedInterval
                                    + ", got " + boggedStart[0]);
                    helper.assertTrue(
                            boggedStop[0] == boggedInterval + 20,
                            "Bogged draw must last 20 ticks, got " + boggedStart[0] + ".." + boggedStop[0]);
                    helper.assertTrue(
                            boggedInterval != skeletonInterval,
                            "The test must distinguish the entity-specific intervals");
                })
                .thenSucceed();
    }

    private static void drownedTridentCycle(GameTestHelper helper) {
        int baseY = TRIDENT_Y;
        fillFloor(helper, baseY, -2, 6, -2, 2);
        Drowned drowned = helper.spawn(EntityType.DROWNED, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, drowned);
        drowned.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.TRIDENT));
        disableGoals(drowned);
        ArmorStand target = spawnTarget(helper, baseY, 3.5D, 0.5D);
        drowned.setTarget(target);

        DrownedTridentDriver driver = new DrownedTridentDriver(drowned);
        driver.start();
        int[] ticks = new int[1];
        int[] projectileTick = new int[] {-1};
        helper.onEachTick(() -> {
            ticks[0]++;
            driver.tick();
            if (projectileTick[0] < 0) {
                List<ThrownTrident> tridents = helper.getLevel().getEntitiesOfClass(
                        ThrownTrident.class,
                        drowned.getBoundingBox().inflate(12.0D),
                        trident -> trident.getOwner() == drowned);
                if (!tridents.isEmpty()) {
                    projectileTick[0] = ticks[0];
                }
            }
        });

        helper.startSequence()
                .thenIdle(30)
                .thenExecute(() -> helper.assertTrue(
                        projectileTick[0] < 0,
                        "No trident may be thrown before the 40 tick interval"))
                .thenIdle(20)
                .thenExecute(() -> helper.assertTrue(
                        projectileTick[0] == 40,
                        "The drowned must throw exactly on driver tick 40, got " + projectileTick[0]))
                .thenSucceed();
    }

    private static void witchHealAndDrink(GameTestHelper helper) {
        int baseY = WITCH_Y;
        fillFloor(helper, baseY, -2, 24, -2, 3);
        Pillager predicate = helper.spawn(EntityType.PILLAGER, at(baseY, 20.5D, 1.0D, 0.5D), null);
        helper.assertFalse(
                WitchHealTargetGoal.needsHealing(predicate),
                "A full-health raider never needs healing");
        predicate.setHealth(predicate.getMaxHealth() - 1.0F);
        helper.assertTrue(
                WitchHealTargetGoal.needsHealing(predicate),
                "An injured raider must be a healing candidate");
        predicate.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 0));
        helper.assertFalse(
                WitchHealTargetGoal.needsHealing(predicate),
                "An injured Regeneration raider above 4 health is skipped");
        predicate.setHealth(4.0F);
        helper.assertTrue(
                WitchHealTargetGoal.needsHealing(predicate),
                "A raider at 4 health or below stays a healing candidate despite Regeneration");
        predicate.setHealth(predicate.getMaxHealth());

        Witch witch = helper.spawn(EntityType.WITCH, at(baseY, 0.5D, 1.0D, 0.5D), null);
        Pillager target = helper.spawn(EntityType.PILLAGER, at(baseY, 3.5D, 1.0D, 0.5D), null);
        target.setInvulnerable(true);
        witch.setTarget(target);
        ServerPlayer player = spawnPlayer(helper, baseY, 1.5D, 1.0D, 0.5D);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ActivationEngine.isActive(witch),
                            "A witch targeting a raider near a player must activate");
                    boolean previous = MobMindConfig.ENABLE_WITCH.getAsBoolean();
                    try {
                        MobMindConfig.ENABLE_WITCH.set(false);
                        float expected = RandomSource.create(123456789L).nextFloat();
                        float actual = WitchDrinkDriver.overrideRandom(
                                witch,
                                RandomSource.create(123456789L));
                        helper.assertTrue(
                                actual == expected,
                                "With the witch profile disabled the vanilla random roll must be returned");
                    } finally {
                        MobMindConfig.ENABLE_WITCH.set(previous);
                    }
                    float overridden = WitchDrinkDriver.overrideRandom(
                            witch,
                            RandomSource.create(123456789L));
                    helper.assertTrue(
                            overridden == 0.0F,
                            "An active witch Brain must use the deterministic self-drink roll");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void evokerSpellCastingDriver(GameTestHelper helper) {
        int baseY = EVOKER_Y;
        fillFloor(helper, baseY, -2, 6, -2, 2);
        Evoker evoker = helper.spawn(EntityType.EVOKER, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, evoker);
        disableGoals(evoker);
        ArmorStand target = spawnTarget(helper, baseY, 3.5D, 0.5D);
        evoker.setTarget(target);
        evoker.spellCastingTickCount = 10;
        evoker.setIsCastingSpell(SpellcasterIllager.IllagerSpell.FANGS);
        SpellCastingDriver driver = new SpellCastingDriver(
                evoker,
                SpellcasterIllager.IllagerSpell.FANGS,
                () -> null);
        // Simulate the old casting goal's stop() clearing the synced spell id.
        evoker.setIsCastingSpell(SpellcasterIllager.IllagerSpell.NONE);
        driver.start();
        helper.assertTrue(
                IllagerAccess.currentSpell(evoker) == SpellcasterIllager.IllagerSpell.FANGS,
                "Driver start must restore the captured casting pose");
        helper.assertTrue(driver.isCasting(), "Driver must report casting while casts remain");

        int[] ticks = new int[1];
        int[] endedTick = new int[] {-1};
        boolean[] clearedEarly = new boolean[1];
        helper.onEachTick(() -> {
            ticks[0]++;
            driver.tick();
            if (IllagerAccess.spellCastingTicks(evoker) > 0
                    && IllagerAccess.currentSpell(evoker) != SpellcasterIllager.IllagerSpell.FANGS) {
                clearedEarly[0] = true;
            }
            if (endedTick[0] < 0 && !driver.isCasting()) {
                endedTick[0] = ticks[0];
            }
        });

        helper.startSequence()
                .thenIdle(15)
                .thenExecute(() -> {
                    helper.assertFalse(clearedEarly[0], "The spell id must not clear while casting");
                    helper.assertTrue(
                            endedTick[0] >= 11 && endedTick[0] <= 12,
                            "Casting must end on the full tick after the remaining ticks reach zero, got driver tick "
                                    + endedTick[0]);
                    helper.assertTrue(
                            IllagerAccess.spellCastingTicks(evoker) == 0,
                            "Vanilla cast counter must have reached zero");
                    helper.assertTrue(
                            IllagerAccess.currentSpell(evoker) == SpellcasterIllager.IllagerSpell.NONE,
                            "Ending the cast must clear the spell id");
                })
                .thenSucceed();
    }

    private static void illusionerCastPreemptsBow(GameTestHelper helper) {
        int baseY = ILLUSIONER_Y;
        fillFloor(helper, baseY, -2, 8, -2, 2);
        Illusioner illusioner = helper.spawn(EntityType.ILLUSIONER, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, illusioner);
        illusioner.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        disableGoals(illusioner);
        ArmorStand target = spawnTarget(helper, baseY, 4.5D, 0.5D);
        illusioner.setTarget(target);
        illusioner.spellCastingTickCount = 10;
        illusioner.setIsCastingSpell(SpellcasterIllager.IllagerSpell.BLINDNESS);
        IllusionerCombatDriver driver = new IllusionerCombatDriver(
                illusioner,
                SpellcasterIllager.IllagerSpell.BLINDNESS);
        driver.start();
        helper.onEachTick(driver::tick);

        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> helper.assertFalse(
                        illusioner.isUsingItem(),
                        "Casting must preempt the illusioner bow while the spell is active"))
                .thenIdle(35)
                .thenExecute(() -> {
                    helper.assertTrue(
                            IllagerAccess.spellCastingTicks(illusioner) == 0,
                            "The cast must be finished by tick 40");
                    helper.assertTrue(
                            IllagerAccess.currentSpell(illusioner) == SpellcasterIllager.IllagerSpell.NONE,
                            "The spell id must be cleared after casting");
                    helper.assertTrue(
                            illusioner.isUsingItem(),
                            "After casting the illusioner must start a new bow draw");
                })
                .thenSucceed();
    }

    private static void raidRoleGroup(GameTestHelper helper) {
        int baseY = RAID_Y;
        fillFloor(helper, baseY, -2, 8, -2, 4);
        ArmorStand target = spawnTarget(helper, baseY, 7.5D, 0.5D);
        Raid raid = new Raid(helper.absolutePos(new BlockPos(4, baseY, 0)), Difficulty.NORMAL);
        double[][] positions = {
                {0.5D, 0.5D}, {1.5D, 0.5D}, {2.5D, 0.5D}, {3.5D, 0.5D},
                {4.5D, 0.5D}, {5.5D, 0.5D}, {6.5D, 0.5D}, {2.5D, 2.5D}
        };
        Vindicator[] raiders = new Vindicator[positions.length];
        for (int index = 0; index < positions.length; index++) {
            Vindicator raider = helper.spawn(
                    EntityType.VINDICATOR,
                    at(baseY, positions[index][0], 1.0D, positions[index][1]),
                    null);
            raider.setCurrentRaid(raid);
            raider.setWave(0);
            raider.setTarget(target);
            raiders[index] = raider;
        }
        raid.setLeader(0, raiders[0]);
        ServerPlayer player = spawnPlayer(helper, baseY, 4.0D, 1.0D, 2.5D);

        helper.startSequence()
                .thenIdle(30)
                .thenExecute(() -> {
                    for (Vindicator raider : raiders) {
                        helper.assertTrue(
                                ActivationEngine.isActive(raider),
                                "Every raid vindicator with a shared target must be active");
                    }
                    helper.assertTrue(
                            RaidRoleService.roleOf(raiders[0]) == null,
                            "The wave leader itself must not receive a member role");
                    int withRole = 0;
                    int pressure = 0;
                    int flank = 0;
                    for (int index = 1; index < raiders.length; index++) {
                        RaidRoleService.Role role = RaidRoleService.roleOf(raiders[index]);
                        if (role == null) {
                            continue;
                        }
                        withRole++;
                        if (role.kind() == RaidRoleKind.PRESSURE) {
                            pressure++;
                        } else if (role.kind() == RaidRoleKind.FLANK) {
                            flank++;
                        }
                    }
                    helper.assertTrue(
                            withRole == raiders.length - 1,
                            "Every non-leader in a squad with its own target must receive a role, got " + withRole);
                    helper.assertTrue(
                            pressure == 2 && flank == raiders.length - 3,
                            "Eight vindicators split into two squads, each with one PRESSURE and the rest FLANK, got "
                                    + pressure + "/" + flank);
                    raid.removeLeader(0);
                    helper.assertTrue(
                            RaidRoleService.roleOf(raiders[1]) == null,
                            "Removing the wave leader must invalidate member roles immediately");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void raidSquadDecoupledTargets(GameTestHelper helper) {
        int baseY = SQUAD_Y;
        fillFloor(helper, baseY, -2, 12, -2, 5);
        ArmorStand targetA = spawnTarget(helper, baseY, 8.5D, 0.5D);
        ArmorStand targetB = spawnTarget(helper, baseY, 6.5D, 3.5D);
        Raid raid = new Raid(helper.absolutePos(new BlockPos(4, baseY, 0)), Difficulty.NORMAL);
        Pillager pillager = helper.spawn(EntityType.PILLAGER, at(baseY, 10.5D, 1.0D, 4.5D), null);

        Vindicator leader = helper.spawn(EntityType.VINDICATOR, at(baseY, 0.5D, 1.0D, 0.5D), null);
        Vindicator vindicatorA = helper.spawn(EntityType.VINDICATOR, at(baseY, 1.5D, 1.0D, 0.5D), null);
        Vindicator vindicatorB = helper.spawn(EntityType.VINDICATOR, at(baseY, 2.5D, 1.0D, 0.5D), null);
        Witch witch = helper.spawn(EntityType.WITCH, at(baseY, 3.5D, 1.0D, 0.5D), null);
        Evoker evoker = helper.spawn(EntityType.EVOKER, at(baseY, 4.5D, 1.0D, 0.5D), null);
        Illusioner illusioner = helper.spawn(EntityType.ILLUSIONER, at(baseY, 5.5D, 1.0D, 0.5D), null);
        Raider[] raiders = {leader, vindicatorA, vindicatorB, witch, evoker, illusioner};
        for (Raider raider : raiders) {
            raider.setCurrentRaid(raid);
            raider.setWave(0);
        }
        Raid boidsRaid = new Raid(helper.absolutePos(new BlockPos(2, baseY, 3)), Difficulty.NORMAL);
        Vindicator boidsLeader = helper.spawn(EntityType.VINDICATOR, at(baseY, 0.5D, 1.0D, 3.5D), null);
        Vindicator boidsMember = helper.spawn(EntityType.VINDICATOR, at(baseY, 1.5D, 1.0D, 3.5D), null);
        boidsLeader.setCurrentRaid(boidsRaid);
        boidsLeader.setWave(0);
        boidsMember.setCurrentRaid(boidsRaid);
        boidsMember.setWave(0);
        boidsRaid.setLeader(0, boidsLeader);
        boidsLeader.setTarget(targetB);
        boidsMember.setTarget(targetB);
        raid.setLeader(0, leader);
        leader.setTarget(targetA);
        vindicatorA.setTarget(targetA);
        vindicatorB.setTarget(targetB);
        ServerPlayer player = spawnPlayer(helper, baseY, 4.0D, 1.0D, 2.5D);
        Integer[] squadIndexRef = new Integer[1];

        helper.startSequence()
                .thenWaitUntil(() -> {
                    for (Raider raider : raiders) {
                        helper.assertTrue(
                                RaidSquadService.isMember(raider),
                                "Raider " + raider.getType() + " must join the squad ledger");
                    }
                })
                .thenExecute(() -> {
                    Integer squadIndex = RaidSquadService.squadIndexOf(leader);
                    helper.assertTrue(squadIndex != null, "The squad index must be visible");
                    squadIndexRef[0] = squadIndex;
                    for (Raider raider : raiders) {
                        helper.assertTrue(
                                squadIndex.equals(RaidSquadService.squadIndexOf(raider)),
                                "Support, no-target and different-target members must share one squad");
                    }
                    helper.assertTrue(
                            RaidSquadService.squadMembers(leader).size() == raiders.length,
                            "The squad must contain every raider type in the wave");
                    helper.assertTrue(
                            MobProfiles.get(EntityType.PILLAGER).allowedRaidRoles(pillager)
                                    .equals(List.of(RaidRoleKind.HOLD_RANGE)),
                            "Pillager must declare only the implemented HOLD_RANGE role");
                })
                .thenWaitUntil(() -> {
                    RaidRoleService.Role roleA = RaidRoleService.roleOf(vindicatorA);
                    RaidRoleService.Role roleB = RaidRoleService.roleOf(vindicatorB);
                    helper.assertTrue(
                            roleA != null
                                    && roleB != null
                                    && RaidRoleService.roleOf(boidsMember) != null,
                            "Squad combat roles must be assigned");
                })
                .thenExecute(() -> {
                    Integer squadIndex = squadIndexRef[0];
                    helper.assertTrue(
                            RaidRoleService.roleOf(leader) == null,
                            "The wave leader must not receive a combat role");
                    RaidRoleService.Role roleA = RaidRoleService.roleOf(vindicatorA);
                    RaidRoleService.Role roleB = RaidRoleService.roleOf(vindicatorB);
                    helper.assertTrue(
                            roleA != null && roleB != null,
                            "Different own targets must still receive squad combat roles");
                    helper.assertTrue(
                            roleA.kind() != roleB.kind()
                                    && (roleA.kind() == RaidRoleKind.PRESSURE || roleA.kind() == RaidRoleKind.FLANK),
                            "Two eligible vindicators must receive PRESSURE and FLANK");
                    helper.assertTrue(
                            RaidRoleService.roleOf(witch) == null
                                    && RaidRoleService.roleOf(evoker) == null
                                    && RaidRoleService.roleOf(illusioner) == null,
                            "Support units must not receive combat roles");

                    helper.assertTrue(
                            RaidSquadService.isMember(boidsMember)
                                    && RaidRoleService.roleOf(boidsMember) != null,
                            "The separate Boids squad must be a Brain-controlled raid member");
                    boidsMember.setDeltaMovement(Vec3.ZERO);
                    RaidSquadService.applyBoids(boidsMember);
                    helper.assertTrue(
                            boidsMember.getDeltaMovement().horizontalDistanceSqr() > 1.0E-9D,
                            "Squad Boids must add a bounded steering contribution");

                    vindicatorB.setTarget(null);
                    helper.assertTrue(
                            RaidRoleService.roleOf(vindicatorB) == null,
                            "A member target change must invalidate only its combat role");
                    helper.assertTrue(
                            RaidSquadService.isMember(vindicatorB)
                                    && squadIndex.equals(RaidSquadService.squadIndexOf(vindicatorB)),
                            "A target change must not remove the member from the squad");

                    raid.removeLeader(0);
                    helper.assertTrue(
                            RaidRoleService.roleOf(vindicatorA) == null,
                            "Removing the wave leader must invalidate combat roles");
                    helper.assertTrue(
                            RaidSquadService.isMember(vindicatorA)
                                    && squadIndex.equals(RaidSquadService.squadIndexOf(vindicatorA)),
                            "Leader loss must not reorder or remove squad members");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void raidVillageSharedRoute(GameTestHelper helper) {
        int baseY = VILLAGE_Y;
        fillFloor(helper, baseY, -2, 12, -2, 8);
        var bedHead = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD);
        helper.setBlock(new BlockPos(2, baseY + 1, 4), bedHead);
        helper.setBlock(new BlockPos(6, baseY + 1, 4), bedHead);
        helper.setBlock(new BlockPos(8, baseY + 1, 6), bedHead);
        ArmorStand target = spawnTarget(helper, baseY, 10.5D, 6.5D);
        Raid raid = new Raid(helper.absolutePos(new BlockPos(5, baseY, 4)), Difficulty.NORMAL);
        Vindicator[] raiders = new Vindicator[3];
        for (int index = 0; index < raiders.length; index++) {
            Vindicator raider = helper.spawn(
                    EntityType.VINDICATOR,
                    at(baseY, 0.5D + index, 1.0D, 0.5D),
                    null);
            raider.setCurrentRaid(raid);
            raider.setWave(0);
            raiders[index] = raider;
        }
        raid.setLeader(0, raiders[0]);
        ServerPlayer player = spawnPlayer(helper, baseY, 5.0D, 1.0D, 2.5D);

        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    Optional<BlockPos> taken = helper.getLevel().getPoiManager().take(
                            holder -> holder.is(PoiTypes.HOME),
                            (holder, pos) -> true,
                            helper.absolutePos(new BlockPos(2, baseY + 1, 4)),
                            12);
                    helper.assertTrue(taken.isPresent(), "Placing a bed must create an occupied HOME POI");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(
                            RaidSquadService.currentWaypoint(raiders[0]) != null,
                            "The shared village route must select a waypoint");
                    for (Vindicator raider : raiders) {
                        helper.assertTrue(
                                RaidSquadService.isMember(raider)
                                        && RaidSquadService.isSharedGoalRunning(raider),
                                "No-target raiders must follow the shared route");
                    }
                })
                .thenExecute(() -> {
                    helper.assertTrue(
                            helper.getLevel().isVillage(raiders[1].blockPosition()),
                            "The occupied HOME POI must establish a village section");
                    BlockPos waypoint = RaidSquadService.currentWaypoint(raiders[0]);
                    helper.assertTrue(waypoint != null, "The shared village route must select a waypoint");
                    for (Vindicator raider : raiders) {
                        helper.assertTrue(
                                RaidSquadService.isMember(raider),
                                "No-target raiders must still be squad members");
                        helper.assertTrue(
                                RaidSquadService.isSharedGoalRunning(raider),
                                "The shared no-target goal must drive village traversal");
                        helper.assertTrue(
                                raider.getTarget() == null,
                                "Shared traversal must not create an attack target");
                        BlockPos otherWaypoint = RaidSquadService.currentWaypoint(raider);
                        helper.assertTrue(
                                waypoint.equals(otherWaypoint),
                                "All squad members must follow the same shared waypoint");
                    }

                    raid.removeLeader(0);
                })
                .thenExecuteAfter(5, () -> {
                    helper.assertTrue(
                            RaidSquadService.currentWaypoint(raiders[1]) != null
                                    && RaidSquadService.isSharedGoalRunning(raiders[1]),
                            "Leader loss must not stop the shared village route");
                    raiders[0].setTarget(target);
                })
                .thenWaitUntil(() -> helper.assertFalse(
                        RaidSquadService.isSharedGoalRunning(raiders[0]),
                        "A raider with an attack target must leave the shared no-target goal"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !RaidSquadService.isSharedGoalRunning(raiders[0]),
                            "A raider with an attack target must leave the shared no-target goal");
                    helper.assertTrue(
                            RaidSquadService.isSharedGoalRunning(raiders[1]),
                            "Other no-target members must keep following the route");
                    raiders[0].setTarget(null);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        RaidSquadService.isSharedGoalRunning(raiders[0]),
                        "The shared route must resume after the target disappears"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            RaidSquadService.isSharedGoalRunning(raiders[0]),
                            "The shared route must resume after the target disappears");
                    raid.stop();
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        !RaidSquadService.isMember(raiders[1])
                                && RaidSquadService.routeOf(raiders[1]) == null,
                        "Stopping the raid must clear the squad ledger and shared route"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            !RaidSquadService.isMember(raiders[1])
                                    && RaidSquadService.routeOf(raiders[1]) == null,
                            "Stopping the raid must clear the squad ledger and shared route");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void safeMovementReturnability(GameTestHelper helper) {
        int baseY = PIT_Y;
        fillSolid(helper, baseY - 2, baseY, -4, 14, -4, 10);
        for (int x = 6; x <= 8; x++) {
            for (int z = 4; z <= 6; z++) {
                helper.setBlock(new BlockPos(x, baseY - 1, z), Blocks.AIR);
                helper.setBlock(new BlockPos(x, baseY, z), Blocks.AIR);
            }
        }

        ArmorStand target = helper.spawn(
                EntityType.ARMOR_STAND,
                at(baseY, 7.5D, -1.0D, 5.5D),
                null);
        target.setNoGravity(true);
        target.setInvulnerable(true);
        Zombie probe = spawnZombie(helper, baseY, 2.5D, 5.5D);
        Zombie melee = spawnZombie(helper, baseY, 1.5D, 5.5D);
        Zombie ranged = spawnZombie(helper, baseY, 0.5D, 5.5D);
        optOutOfActivation(helper, probe, melee, ranged);
        melee.setTarget(target);

        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    probe.setOnGround(true);
                    melee.setOnGround(true);
                    ranged.setOnGround(true);
                    Vec3 pitTarget = helper.absoluteVec(at(baseY, 7.5D, -1.0D, 5.5D));
                    PathService.SafeProbe probeResult = PathService.probeSafe(
                            probe,
                            pitTarget.x,
                            pitTarget.y,
                            pitTarget.z,
                            1);
                    helper.assertTrue(
                            probeResult.path() != null,
                            "A forward path into the pit must exist");
                    helper.assertTrue(
                            probeResult.reachedTarget() && !probeResult.returnable(),
                            "The pit destination must be reachable but not returnable, reached="
                                    + probeResult.reachedTarget()
                                    + ", returnable=" + probeResult.returnable()
                                    + ", prefix=" + probeResult.safePrefix()
                                    + ", nodes=" + probeResult.path().getNodeCount()
                                    + ", canReach=" + probeResult.path().canReach()
                                    + ", end=" + probeResult.path().getEndNode());
                    helper.assertFalse(
                            probeResult.completeAndSafe(),
                            "An unrecoverable destination must not be a safe complete path");

                    SafeMovement.PointOutcome ordinary = SafeMovement.moveToPoint(
                            probe,
                            pitTarget.x,
                            pitTarget.y,
                            pitTarget.z,
                            1.0D,
                            "pit-ordinary");
                    helper.assertTrue(
                            ordinary == SafeMovement.PointOutcome.UNSAFE,
                            "Ordinary movement must refuse a non-returnable destination, got " + ordinary);
                    helper.assertTrue(
                            probe.getNavigation().getPath() == null,
                            "Refused ordinary movement must not install a path");

                    SafeMovement.TargetOutcome enter = SafeMovement.moveToTarget(
                            melee,
                            target,
                            1.0D,
                            SafeMovement.TargetPolicy.melee());
                    helper.assertTrue(
                            enter == SafeMovement.TargetOutcome.ENTER_UNSAFE,
                            "Melee must enter when no edge can reach the target, got " + enter);
                    helper.assertTrue(
                            melee.getNavigation().getPath() != null,
                            "The target-entry exception must install a forward path");
                    helper.assertTrue(
                            melee.getTarget() == target,
                            "Entering an unsafe area must not clear the target");

                    SafeMovement.TargetOutcome edge = SafeMovement.moveToTarget(
                            ranged,
                            target,
                            1.0D,
                            SafeMovement.TargetPolicy.ranged(10.0D));
                    helper.assertTrue(
                            edge == SafeMovement.TargetOutcome.EDGE_MOVE,
                            "Ranged units must prefer an attack edge over entering the pit, got " + edge);
                    var edgePath = ranged.getNavigation().getPath();
                    int rimY = helper.absolutePos(new BlockPos(0, baseY + 1, 0)).getY();
                    helper.assertTrue(
                            edgePath != null
                                    && edgePath.getEndNode() != null
                                    && edgePath.getEndNode().y >= rimY,
                            "The edge path must stay at the rim, not at the pit bottom: end="
                                    + (edgePath == null ? null : edgePath.getEndNode())
                                    + ", rimY=" + rimY);
                })
                .thenSucceed();
    }

    private static void layeredPathAsyncBasic(GameTestHelper helper) {
        int baseY = LAYERED_Y;
        fillSolid(helper, baseY - 2, baseY, -4, 30, -4, 4);
        fillSolid(helper, baseY + 1, baseY + 2, 6, 6, -2, 2);
        Mob zombie = helper.spawn(EntityType.ZOMBIE_VILLAGER, at(baseY, 1.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, zombie);
        boolean previous = MobMindConfig.ENABLE_LAYERED_PATHFINDING.getAsBoolean();
        String previousTypes = MobMindConfig.LAYERED_PATHFINDING_TYPES.get();
        int previousVisited = MobMindConfig.LAYERED_MAX_VISITED_NODES.getAsInt();
        int previousVertical = MobMindConfig.LAYERED_VERTICAL_RADIUS.getAsInt();
        MobMindConfig.ENABLE_LAYERED_PATHFINDING.set(true);
        MobMindConfig.LAYERED_PATHFINDING_TYPES.set("minecraft:zombie_villager");
        MobMindConfig.LAYERED_VERTICAL_RADIUS.set(8);
        Vec3 target = helper.absoluteVec(at(baseY, 22.5D, 1.0D, 0.5D));
        int budgetY = LAYERED_BUDGET_Y;
        fillSolid(helper, budgetY - 4, budgetY, -9, 15, -9, 9);
        for (int y = budgetY + 1; y <= budgetY + 3; y++) {
            for (int x = 11; x <= 13; x++) {
                for (int z = -1; z <= 1; z++) {
                    boolean shell = x == 11 || x == 13 || z == -1 || z == 1 || y == budgetY + 3;
                    helper.setBlock(new BlockPos(x, y, z), shell ? Blocks.STONE : Blocks.AIR);
                }
            }
        }

        Mob budgetZombie = helper.spawn(EntityType.ZOMBIE_VILLAGER, at(budgetY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, budgetZombie);
        Vec3 budgetTarget = helper.absoluteVec(at(budgetY, 12.5D, 1.0D, 0.5D));

        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    zombie.setOnGround(true);
                    PathService.SafeResult first = PathService.requestSafe(
                            zombie,
                            target.x,
                            target.y,
                            target.z,
                            1,
                            "layered-async-basic",
                            false,
                            LayeredPathService.Purpose.ORDINARY);
                    helper.assertTrue(
                            first.status() == PathService.Status.CANCELLED,
                            "The first Layered request must be queued, got " + first.status());
                })
                .thenWaitUntil(() -> {
                    PathService.SafeResult result = PathService.requestSafe(
                            zombie,
                            target.x,
                            target.y,
                            target.z,
                            1,
                            "layered-async-basic",
                            false,
                            LayeredPathService.Purpose.ORDINARY);
                    helper.assertTrue(
                            result.status() == PathService.Status.SUCCESS,
                            "Waiting for a reachable Layered route, last status=" + result.status());
                    helper.assertTrue(
                            result.path() != null && result.path().canReach(),
                            "A successful Layered route must reach its target");
                    helper.assertTrue(
                            result.path().getNodeCount() > 1,
                            "The route must leave the start node");
                })
                .thenExecute(() -> {
                    MobMindConfig.LAYERED_MAX_VISITED_NODES.set(256);
                    budgetZombie.setOnGround(true);
                    PathService.SafeResult first = PathService.requestSafe(
                            budgetZombie,
                            budgetTarget.x,
                            budgetTarget.y,
                            budgetTarget.z,
                            1,
                            "layered-budget",
                            false,
                            LayeredPathService.Purpose.ORDINARY);
                    helper.assertTrue(
                            first.status() == PathService.Status.CANCELLED,
                            "The first budget request must be queued, got " + first.status());
                })
                .thenWaitUntil(() -> {
                    PathService.SafeResult result = PathService.requestSafe(
                            budgetZombie,
                            budgetTarget.x,
                            budgetTarget.y,
                            budgetTarget.z,
                            1,
                            "layered-budget",
                            false,
                            LayeredPathService.Purpose.ORDINARY);
                    helper.assertTrue(
                            result.status() == PathService.Status.CANCELLED
                                    || result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED,
                            "Budget exhaustion must not be reported as success or UNREACHABLE, got "
                                    + result.status());
                    helper.assertTrue(
                            result.status() == PathService.Status.NODE_BUDGET_EXHAUSTED,
                            "Waiting for the 256-node budget to exhaust");
                })
                .thenExecute(() -> {
                    MobMindConfig.LAYERED_MAX_VISITED_NODES.set(previousVisited);
                    budgetZombie.setOnGround(true);
                    Vec3 preInstall = helper.absoluteVec(at(budgetY, 0.5D, 1.0D, 5.5D));
                    SafeMovement.PointOutcome outcome = SafeMovement.moveToPoint(
                            budgetZombie,
                            preInstall.x,
                            preInstall.y,
                            preInstall.z,
                            1.0D,
                            "layered-preinstall");
                    helper.assertTrue(
                            outcome == SafeMovement.PointOutcome.KEEP_CURRENT,
                            "The first movement request must wait for the Pre install, got " + outcome);
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        budgetZombie.getNavigation().getPath() != null,
                        "The Layered result must be installed into PathNavigation from Pre"))
                .thenExecute(() -> {
                    MobMindConfig.ENABLE_LAYERED_PATHFINDING.set(previous);
                    MobMindConfig.LAYERED_PATHFINDING_TYPES.set(previousTypes);
                    MobMindConfig.LAYERED_MAX_VISITED_NODES.set(previousVisited);
                    MobMindConfig.LAYERED_VERTICAL_RADIUS.set(previousVertical);
                })
                .thenSucceed();
    }

    private static void layeredSnapshotVersion(GameTestHelper helper) {
        int baseY = LAYERED_SNAPSHOT_Y;
        BlockPos relative = new BlockPos(0, baseY, 0);
        helper.setBlock(relative, Blocks.STONE);
        ServerLevel level = helper.getLevel();
        BlockPos absolute = helper.absolutePos(relative);
        long before = ChunkVersions.version(level, absolute.getX() >> 4, absolute.getZ() >> 4);
        PathSnapshot snapshot = PathSnapshotCache.capture(level, absolute, 8, 8);
        helper.assertTrue(snapshot != null, "The loaded arena must produce a snapshot");
        helper.assertTrue(
                snapshot.getBlockState(absolute).is(Blocks.STONE),
                "The snapshot must contain the original stone block");

        helper.setBlock(relative, Blocks.AIR);
        long after = ChunkVersions.version(level, absolute.getX() >> 4, absolute.getZ() >> 4);
        helper.assertTrue(after > before, "A block write must increment the chunk version");
        helper.assertTrue(
                snapshot.getBlockState(absolute).is(Blocks.STONE),
                "An immutable snapshot must not observe later writes");
        PathSnapshot fresh = PathSnapshotCache.capture(level, absolute, 8, 8);
        helper.assertTrue(fresh != null, "A fresh snapshot must still be capturable");
        helper.assertTrue(
                fresh.getBlockState(absolute).isAir(),
                "A changed chunk must not reuse the stale cached section");
        helper.succeed();
    }

    private static void raidOutsideVillageApproach(GameTestHelper helper) {
        int baseY = RAID_APPROACH_Y;
        fillFloor(helper, baseY, -2, 40, -2, 2);
        Vindicator raider = helper.spawn(EntityType.VINDICATOR, at(baseY, 0.5D, 1.0D, 0.5D), null);
        disableGoals(raider);
        Raid raid = new Raid(helper.absolutePos(new BlockPos(30, baseY, 0)), Difficulty.NORMAL);
        raider.setCurrentRaid(raid);
        raider.setWave(0);
        double startX = raider.getX();

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        raider.getX() > startX + 3.0D,
                        "A stalled outside-village raider must fall back toward the raid center, x="
                                + raider.getX() + ", startX=" + startX))
                .thenSucceed();
    }

    private static void safeMovementLongChase(GameTestHelper helper) {
        int baseY = LONG_CHASE_Y;
        fillSolid(helper, baseY - 4, baseY, -2, 3, -2, 2);
        fillSolid(helper, baseY - 4, baseY - 2, 4, 60, -2, 2);
        ArmorStand target = helper.spawn(
                EntityType.ARMOR_STAND,
                at(baseY, 50.5D, -1.0D, 0.5D),
                null);
        target.setNoGravity(true);
        target.setInvulnerable(true);
        Zombie zombie = spawnZombie(helper, baseY, 0.5D, 0.5D);
        optOutOfActivation(helper, zombie);
        zombie.setTarget(target);

        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    zombie.setOnGround(true);
                    SafeMovement.TargetOutcome outcome = SafeMovement.moveToTarget(
                            zombie,
                            target,
                            1.0D,
                            SafeMovement.TargetPolicy.melee());
                    helper.assertTrue(
                            outcome != SafeMovement.TargetOutcome.NO_PATH,
                            "A long target beyond the safe prefix must still be chased, got " + outcome);
                    helper.assertTrue(
                            zombie.getNavigation().getPath() != null,
                            "A reachable partial forward path must be installed");
                })
                .thenSucceed();
    }

    private static void raidWitchFollowSwiftness(GameTestHelper helper) {
        int baseY = WITCH_FOLLOW_Y;
        fillFloor(helper, baseY, -2, 16, -2, 8);
        var bedHead = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.PART, BedPart.HEAD);
        helper.setBlock(new BlockPos(13, baseY + 1, 4), bedHead);
        helper.setBlock(new BlockPos(13, baseY + 1, 6), bedHead);
        helper.setBlock(new BlockPos(12, baseY + 1, 7), bedHead);
        Raid raid = new Raid(helper.absolutePos(new BlockPos(8, baseY, 4)), Difficulty.NORMAL);
        Witch witch = helper.spawn(EntityType.WITCH, at(baseY, 1.0D, 1.0D, 3.5D), null);
        witch.setCurrentRaid(raid);
        witch.setWave(0);
        witch.targetSelector.removeAllGoals(goal -> true);
        ServerPlayer player = spawnPlayer(helper, baseY, 5.0D, 1.0D, 2.5D);

        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    Optional<BlockPos> taken = helper.getLevel().getPoiManager().take(
                            holder -> holder.is(PoiTypes.HOME),
                            (holder, pos) -> true,
                            helper.absolutePos(new BlockPos(13, baseY + 1, 4)),
                            16);
                    helper.assertTrue(taken.isPresent(), "Placing a bed must create an occupied HOME POI");
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        RaidSquadService.isMember(witch)
                                && RaidSquadService.isSharedGoalRunning(witch),
                        "A no-target witch must follow the shared village route: member="
                                + RaidSquadService.isMember(witch)
                                + ", running=" + RaidSquadService.isSharedGoalRunning(witch)
                                + ", village=" + helper.getLevel().isVillage(witch.blockPosition())
                                + ", route=" + RaidSquadService.routeOf(witch)
                                + ", tick=" + witch.tickCount
                                + ", fullDetail=" + ActivationEngine.isFullDetail(witch)
                                + ", target=" + witch.getTarget()
                                + ", pos=" + witch.position()))
                .thenWaitUntil(() -> helper.assertTrue(
                        witch.hasEffect(MobEffects.SPEED),
                        "A separated following witch must self-drink swiftness: route="
                                + RaidSquadService.routeOf(witch)
                                + ", eligible=" + WitchDrinkDriver.followSwiftnessEligible(witch)
                                + ", drinking=" + witch.isDrinkingPotion()
                                + ", pos=" + witch.position()))
                .thenExecute(() -> {
                    helper.assertTrue(
                            witch.hasEffect(MobEffects.SPEED),
                            "Follow-state swiftness self-drink must use the vanilla effect");
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void spiderLightGate(GameTestHelper helper) {
        int baseY = SPIDER_Y;
        fillFloor(helper, baseY, -2, 20, -6, 6);
        helper.setBlock(new BlockPos(0, baseY + 1, 1), Blocks.TORCH);
        Spider bright = helper.spawn(EntityType.SPIDER, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, bright);

        for (int y = 1; y <= 4; y++) {
            for (int x = 10; x <= 14; x++) {
                for (int z = -2; z <= 2; z++) {
                    boolean perimeter = x == 10 || x == 14 || z == -2 || z == 2;
                    if (perimeter || y == 4) {
                        helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.STONE);
                    }
                }
            }
        }
        Spider dark = helper.spawn(EntityType.SPIDER, at(baseY, 12.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, dark);
        SpiderProfile profile = new SpiderProfile();

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        bright.getLightLevelDependentMagicValue() >= 0.5F
                                && dark.getLightLevelDependentMagicValue() < 0.5F,
                        "Spider light levels must settle"))
                .thenExecute(() -> {
                    helper.assertTrue(
                            bright.getLightLevelDependentMagicValue() >= 0.5F,
                            "The torch-lit spider must report a bright light value");
                    helper.assertFalse(
                            profile.canActivate(bright),
                            "A bright spider must remain on the vanilla Brain");
                    helper.assertTrue(
                            dark.getLightLevelDependentMagicValue() < 0.5F,
                            "The enclosed spider must report a dark light value, got "
                                    + dark.getLightLevelDependentMagicValue());
                    helper.assertTrue(
                            profile.canActivate(dark),
                            "A dark spider must be eligible for the Brain");
                })
                .thenSucceed();
    }

    private static void guardianBeamStateMachine(GameTestHelper helper) {
        int baseY = GUARDIAN_BEAM_Y;
        fillFloor(helper, baseY, -2, 16, -2, 2);
        Guardian guardian = helper.spawn(EntityType.GUARDIAN, at(baseY, 0.5D, 1.0D, 0.5D), null);
        helper.assertTrue(
                helper.getLevel().getBlockState(guardian.blockPosition().below()).is(Blocks.STONE),
                "Guardian arena floor must exist directly below the spawn, state="
                        + helper.getLevel().getBlockState(guardian.blockPosition().below()));
        guardian.setNoGravity(true);
        optOutOfActivation(helper, guardian);
        ArmorStand target = spawnTarget(helper, baseY, 12.5D, 0.5D);
        disableGoals(guardian);
        guardian.setTarget(target);
        GuardianBeamDriver driver = new GuardianBeamDriver(guardian);
        driver.start();

        int[] ticks = new int[1];
        int[] activeTick = new int[] {-1};
        int[] targetClearedTick = new int[] {-1};
        int[] activeClearedTick = new int[] {-1};
        int[] lineOfSightFailTick = new int[] {-1};
        Object[] activeTarget = new Object[1];
        boolean[] wasTarget = new boolean[1];
        boolean[] wasActive = new boolean[1];
        helper.onEachTick(() -> {
            ticks[0]++;
            if (lineOfSightFailTick[0] < 0 && !guardian.hasLineOfSight(target)) {
                lineOfSightFailTick[0] = ticks[0];
            }
            driver.tick();
            boolean hasTarget = guardian.getTarget() != null;
            boolean active = guardian.hasActiveAttackTarget();
            if (active && activeTick[0] < 0) {
                activeTick[0] = ticks[0];
                activeTarget[0] = guardian.getActiveAttackTarget();
            }
            if (!hasTarget && wasTarget[0] && targetClearedTick[0] < 0) {
                targetClearedTick[0] = ticks[0];
            }
            if (!active && wasActive[0] && activeClearedTick[0] < 0) {
                activeClearedTick[0] = ticks[0];
            }
            wasTarget[0] = hasTarget;
            wasActive[0] = active;
        });

        int duration = guardian.getAttackDuration();
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> helper.assertTrue(
                        activeTick[0] < 0,
                        "The -10 warm-up must not activate the beam in the first five ticks"))
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            activeTick[0] == 10,
                            "The beam must activate on driver tick 10, got " + activeTick[0]);
                    helper.assertTrue(
                            activeTarget[0] == target,
                            "The active beam target must be the current target");
                })
                .thenIdle(85)
                .thenExecute(() -> {
                    helper.assertTrue(
                            targetClearedTick[0] == 10 + duration,
                            "The beam must finish after " + duration + " ticks and clear the target, got "
                                    + targetClearedTick[0] + ", first LOS failure at "
                                    + lineOfSightFailTick[0] + ", guardian " + guardian.position()
                                    + ", target " + target.position());
                    helper.assertTrue(
                            activeClearedTick[0] > targetClearedTick[0]
                                    && activeClearedTick[0] <= targetClearedTick[0] + 2,
                            "The stop cleanup must clear the active target on the next full tick, got "
                                    + activeClearedTick[0]);
                    helper.assertFalse(
                            guardian.hasActiveAttackTarget(),
                            "The active beam target must be cleared after stop cleanup");
                })
                .thenSucceed();
    }

    private static void guardianWaterGate(GameTestHelper helper) {
        int baseY = GUARDIAN_WATER_Y;
        fillFloor(helper, baseY, -2, 36, -4, 4);
        Guardian dry = helper.spawn(EntityType.GUARDIAN, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, dry);

        int centerX = 30;
        for (int y = 1; y <= 3; y++) {
            for (int x = centerX - 2; x <= centerX + 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    boolean perimeter = x == centerX - 2 || x == centerX + 2 || z == -2 || z == 2;
                    if (perimeter) {
                        helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.STONE);
                    }
                }
            }
        }
        for (int y = 1; y <= 2; y++) {
            for (int x = centerX - 1; x <= centerX + 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.WATER);
                }
            }
        }
        Guardian wet = helper.spawn(EntityType.GUARDIAN, at(baseY, centerX + 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, wet);
        GuardianProfile profile = new GuardianProfile();

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        wet.isInWater(),
                        "The guardian in the pool must enter water"))
                .thenExecute(() -> {
                    helper.assertFalse(dry.isInWater(), "The dry guardian must not be in water");
                    helper.assertFalse(
                            profile.canActivate(dry),
                            "A guardian outside water must stay vanilla");
                    helper.assertTrue(
                            wet.isInWater(),
                            "The guardian in the pool must be in water: pos=" + wet.position()
                                    + ", tick=" + wet.tickCount
                                    + ", fluid=" + helper.getLevel().getFluidState(wet.blockPosition())
                                    + ", block=" + helper.getLevel().getBlockState(wet.blockPosition()));
                    helper.assertTrue(
                            profile.canActivate(wet),
                            "A guardian in water must be eligible for the Brain");
                })
                .thenSucceed();
    }

    private static void creeperSwellDriver(GameTestHelper helper) {
        int baseY = CREEPER_Y;
        fillFloor(helper, baseY, -2, 12, -2, 2);
        Creeper creeper = helper.spawn(EntityType.CREEPER, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, creeper);
        ArmorStand target = spawnTarget(helper, baseY, 2.5D, 0.5D);
        disableGoals(creeper);
        creeper.setTarget(target);
        CreeperSwellDriver driver = new CreeperSwellDriver(creeper);
        helper.onEachTick(driver::tick);

        helper.startSequence()
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertTrue(driver.isActive(), "A target within 3 blocks must activate the swell rule");
                    helper.assertTrue(
                            creeper.getSwellDir() == 1,
                            "A visible target within 7 blocks must set the swell direction to 1");
                })
                .thenExecute(() -> teleport(helper, target, baseY, 10.5D, 1.0D, 0.5D))
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertFalse(driver.isActive(), "A target beyond 7 blocks must stop the swell rule");
                    helper.assertTrue(
                            creeper.getSwellDir() == -1,
                            "A target beyond 7 blocks must set the swell direction to -1");
                })
                .thenExecute(() -> teleport(helper, target, baseY, 2.5D, 1.0D, 0.5D))
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertTrue(driver.isActive(), "Bringing the target back must reactivate the swell rule");
                    helper.assertTrue(creeper.getSwellDir() == 1, "The swell direction must return to 1");
                })
                .thenExecute(() -> {
                    helper.setBlock(new BlockPos(1, baseY + 1, 0), Blocks.STONE);
                    helper.setBlock(new BlockPos(1, baseY + 2, 0), Blocks.STONE);
                })
                .thenIdle(4)
                .thenExecute(() -> helper.assertTrue(
                        creeper.getSwellDir() == -1,
                        "Blocked line of sight must set the swell direction to -1"))
                .thenSucceed();
    }

    private static void phantomSweepCatAndPhase(GameTestHelper helper) {
        int baseY = PHANTOM_Y;
        fillFloor(helper, baseY, -2, 16, -6, 6);
        Phantom phantom = helper.spawn(EntityType.PHANTOM, at(baseY, 0.5D, 6.0D, 0.5D), null);
        phantom.setNoGravity(true);
        phantom.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 400, 0));
        optOutOfActivation(helper, phantom);
        ArmorStand target = spawnTarget(helper, baseY, 6.5D, 0.5D);
        disableGoals(phantom);
        phantom.setTarget(target);
        phantom.attackPhase = Phantom.AttackPhase.SWOOP;
        PhantomSweepDriver driver = new PhantomSweepDriver(phantom);
        driver.start();
        helper.onEachTick(driver::tick);

        helper.startSequence()
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertTrue(
                            phantom.attackPhase == Phantom.AttackPhase.SWOOP,
                            "The driver must keep the SWOOP phase until the sweep ends");
                    helper.assertTrue(
                            Math.abs(phantom.moveTargetPoint.x - target.getX()) < 0.01D
                                    && Math.abs(phantom.moveTargetPoint.z - target.getZ()) < 0.01D,
                            "The move target must track the target position with bounded lead, got "
                                    + phantom.moveTargetPoint);
                    helper.assertTrue(
                            phantom.moveTargetPoint.y > target.getY(),
                            "The move target must use the target's mid-height");
                })
                .thenExecute(() -> {
                    Cat cat = helper.spawn(EntityType.CAT, at(baseY, 10.5D, 1.0D, 0.5D), null);
                    cat.setNoAi(true);
                })
                .thenIdle(26)
                .thenExecute(() -> {
                    helper.assertTrue(
                            phantom.getTarget() == null,
                            "A cat within 16 blocks must abort SWOOP and clear the target");
                    helper.assertTrue(
                            phantom.attackPhase == Phantom.AttackPhase.CIRCLE,
                            "Aborting SWOOP must return the phantom to CIRCLE");
                })
                .thenSucceed();
    }

    private static void nativeReadonlyAdapters(GameTestHelper helper) {
        int baseY = NATIVE_Y;
        fillFloor(helper, baseY, -2, 20, -2, 6);
        Piglin piglinA = helper.spawn(EntityType.PIGLIN, at(baseY, 0.5D, 1.0D, 0.5D), null);
        Piglin piglinB = helper.spawn(EntityType.PIGLIN, at(baseY, 1.5D, 1.0D, 0.5D), null);
        Hoglin hoglin = helper.spawn(EntityType.HOGLIN, at(baseY, 4.5D, 1.0D, 0.5D), null);
        Warden warden = helper.spawn(EntityType.WARDEN, at(baseY, 8.5D, 1.0D, 0.5D), null);
        Creaking creaking = helper.spawn(EntityType.CREAKING, at(baseY, 12.5D, 1.0D, 0.5D), null);
        Breeze breeze = helper.spawn(EntityType.BREEZE, at(baseY, 16.5D, 1.0D, 0.5D), null);
        // GameTest runs in the overworld; pin the zombification gate so the
        // overlay gate is tested in isolation.
        piglinA.setImmuneToZombification(true);
        piglinB.setImmuneToZombification(true);
        hoglin.setImmuneToZombification(true);
        ServerPlayer player = spawnPlayer(helper, baseY, 8.0D, 1.0D, 3.5D);
        List<Mob> natives = List.of(piglinA, hoglin, warden, creaking, breeze);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    for (Mob nativeMob : natives) {
                        helper.assertFalse(
                                ActivationEngine.isActive(nativeMob),
                                "Native-Brain mobs must never receive a GoalSelector Brain: " + nativeMob.getType());
                    }
                    helper.assertTrue(
                            NativeBrainManager.isConstraintManaged(piglinA),
                            "Piglin adapter must opt into the constraint guard");
                    helper.assertTrue(
                            NativeBrainManager.isConstraintManaged(hoglin),
                            "Hoglin adapter must opt into the constraint guard");
                    helper.assertTrue(
                            NativeBrainManager.isConstraintManaged(breeze),
                            "Breeze adapter must opt into the constraint guard");
                    helper.assertFalse(
                            NativeBrainManager.isConstraintManaged(warden),
                            "Warden adapter must stay strictly read-only");
                    helper.assertFalse(
                            NativeBrainManager.isConstraintManaged(creaking),
                            "Creaking adapter must stay strictly read-only");

                    NativeBrainContext wardenContext = NativeBrainContext.capture(warden);
                    NativeBrainContext creakingContext = NativeBrainContext.capture(creaking);
                    helper.assertFalse(
                            NativeBrainProfiles.get(EntityType.WARDEN).canApplyOverlay(warden, wardenContext),
                            "Warden must never accept a movement overlay");
                    helper.assertFalse(
                            NativeBrainProfiles.get(EntityType.CREAKING).canApplyOverlay(creaking, creakingContext),
                            "Creaking must never accept a movement overlay");
                    NativeBrainContext breezeContext = NativeBrainContext.capture(breeze);
                    helper.assertFalse(
                            NativeBrainProfiles.get(EntityType.BREEZE).canApplyOverlay(breeze, breezeContext),
                            "A Breeze without trial membership must not receive an overlay");

                    for (Mob nativeMob : natives) {
                        NativeBrainContext before = NativeBrainContext.capture(nativeMob);
                        nativeMob.setDeltaMovement(Vec3.ZERO);
                        NativeBrainManager.applyOverlay(nativeMob);
                        NativeBrainContext after = NativeBrainContext.capture(nativeMob);
                        helper.assertTrue(
                                before.equals(after),
                                "Refreshing and applying the adapter must not change Brain/target state for "
                                        + nativeMob.getType() + ": " + before + " != " + after);
                    }
                    helper.assertTrue(
                            warden.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D
                                    && creaking.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                            "Strictly read-only adapters must not add movement");
                })
                .thenExecute(() -> {
                    Vec3 piglinPosition = piglinA.position();
                    piglinB.setPos(piglinPosition.x + 1.0D, piglinPosition.y, piglinPosition.z);
                    piglinA.setDeltaMovement(Vec3.ZERO);
                    piglinB.setDeltaMovement(Vec3.ZERO);
                    NativeBrainProfile piglinProfile = NativeBrainProfiles.get(EntityType.PIGLIN);
                    NativeBrainContext piglinContext = NativeBrainContext.capture(piglinA);
                    helper.assertTrue(
                            piglinProfile.canApplyOverlay(piglinA, piglinContext),
                            "A normal live piglin must pass the overlay gate: " + piglinContext);
                    NativeBrainManager.applyOverlay(piglinA);
                    helper.assertTrue(
                            piglinA.getDeltaMovement().horizontalDistanceSqr() > 1.0E-7D,
                            "A nearby same-type piglin must receive a bounded separation push");
                    helper.assertTrue(
                            piglinA.getDeltaMovement().horizontalDistanceSqr() <= 0.0625D,
                            "The native overlay must respect its speed ceiling");
                })
                .thenExecute(() -> {
                    boolean previous = MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean();
                    try {
                        MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(false);
                        piglinA.setDeltaMovement(Vec3.ZERO);
                        NativeBrainManager.applyOverlay(piglinA);
                        helper.assertTrue(
                                piglinA.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                                "Disabled native overlay must not change velocity");
                    } finally {
                        MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(previous);
                    }
                    removePlayer(helper, player);
                })
                .thenSucceed();
    }

    private static void compositeNavigationAndNautilusBrain(GameTestHelper helper) {
        int baseY = COMPOSITE_Y;
        fillFloor(helper, baseY, -2, 12, -2, 4);
        Spider spider = helper.spawn(
                EntityType.SPIDER,
                at(baseY, 0.5D, 1.0D, 0.5D),
                EntitySpawnReason.STRUCTURE);
        optOutOfActivation(helper, spider);
        Skeleton skeleton = helper.spawn(
                EntityType.SKELETON,
                at(baseY, 0.5D, 1.0D, 0.5D),
                EntitySpawnReason.STRUCTURE);
        optOutOfActivation(helper, skeleton);
        skeleton.startRiding(spider, true, true);
        helper.assertTrue(
                skeleton.getNavigation() == spider.getNavigation(),
                "Before composite activation the controlling rider must resolve the mount navigation");

        ZombieNautilus nautilus = helper.spawn(
                EntityType.ZOMBIE_NAUTILUS,
                at(baseY, 6.5D, 1.0D, 2.5D),
                EntitySpawnReason.NATURAL);
        optOutOfActivation(helper, nautilus);
        Drowned drowned = helper.spawn(
                EntityType.DROWNED,
                at(baseY, 6.5D, 1.0D, 2.5D),
                EntitySpawnReason.NATURAL);
        optOutOfActivation(helper, drowned);
        ArmorStand nautilusTarget = spawnVulnerableTarget(helper, baseY, 9.5D, 2.5D);
        drowned.startRiding(nautilus, true, true);
        drowned.setTarget(nautilusTarget);
        // Keep the vanilla charge from starting during the ownership checks.
        // This memory is a test-only setup hook and is not the target memory.
        nautilus.getBrain().setMemory(MemoryModuleType.CHARGE_COOLDOWN_TICKS, 200);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.isActiveSpider(spider),
                            "The spider jockey must be an active composite");
                    helper.assertTrue(
                            CompositeControl.absorbsMovement(skeleton),
                            "The skeleton rider movement must be absorbed");
                    helper.assertTrue(
                            skeleton.getNavigation() != spider.getNavigation(),
                            "An absorbed rider must resolve its own navigation instead of the mount's");
                    helper.assertTrue(
                            CompositeControl.targetReachNavigation(skeleton) == spider.getNavigation(),
                            "Target reachability must still probe from the mount");

                    helper.assertTrue(
                            CompositeControl.isNautilusTargetMemory(
                                    nautilus.getBrain(),
                                    MemoryModuleType.ATTACK_TARGET),
                            "The nautilus Brain must expose the rider target read view");
                    helper.assertTrue(
                            CompositeControl.riderTargetForBrain(nautilus.getBrain()) == nautilusTarget,
                            "The nautilus charge target must come only from the rider's existing target");
                    Optional<?> viewedTarget = nautilus.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET);
                    helper.assertTrue(
                            viewedTarget.isPresent() && viewedTarget.get() == nautilusTarget,
                            "Brain.getMemory(ATTACK_TARGET) must return the read-only rider target view");
                    nautilus.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                    helper.assertTrue(
                            CompositeControl.riderTargetForBrain(nautilus.getBrain()) == nautilusTarget,
                            "Erasing the read view must be a no-op while the composite is active");
                    helper.assertFalse(
                            CompositeControl.absorbsMovement(drowned),
                            "Outside a charge the controlling drowned owns movement and is not absorbed");
                    CompositeControl.onChargeStart(nautilus);
                    helper.assertTrue(
                            CompositeControl.absorbsMovement(drowned),
                            "During the vanilla charge the mount owns movement and the rider is absorbed");
                    CompositeControl.onChargeStop(nautilus);
                    helper.assertFalse(
                            CompositeControl.absorbsMovement(drowned),
                            "Ending the charge must return movement ownership to the rider");
                })
                .thenExecute(() -> {
                    CompositeControl.onMobLeave(helper.getLevel(), nautilus);
                    helper.assertFalse(
                            CompositeControl.isNautilusTargetMemory(
                                    nautilus.getBrain(),
                                    MemoryModuleType.ATTACK_TARGET),
                            "Releasing the composite must remove the read view");
                    helper.assertFalse(
                            CompositeControl.absorbsMovement(drowned),
                            "Releasing the composite must stop absorbing the rider");
                    helper.assertTrue(
                            nautilus.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).isEmpty(),
                            "The rider target must never have been written into the nautilus Brain memory");
                    helper.assertTrue(
                            drowned.getTarget() == nautilusTarget,
                            "The composite must not rewrite the rider's target");
                })
                .thenSucceed();
    }

    private static void eventProvidersCleanup(GameTestHelper helper) {
        int baseY = EVENT_Y;
        fillFloor(helper, baseY, -2, 10, -2, 3);
        Pillager patrol = helper.spawn(EntityType.PILLAGER, at(baseY, 0.5D, 1.0D, 0.5D), null);
        optOutOfActivation(helper, patrol);
        patrol.setPatrolTarget(helper.absolutePos(new BlockPos(2, baseY, 0)));
        patrol.setPatrolLeader(true);
        PatrolEventContext first = PatrolContextProvider.contextOf(patrol);
        helper.assertTrue(first != null && first.patrolling(), "Patrolling pillager must expose patrol context");
        helper.assertFalse(first.activeRaid(), "Without a raid the patrol context is not in a raid");
        helper.assertTrue(
                IllagerAccess.isInPatrolContext(patrol),
                "A non-raid patrol must be recognized as patrol context");
        int firstEpoch = first.epoch();
        patrol.setPatrolTarget(helper.absolutePos(new BlockPos(3, baseY, 0)));
        PatrolEventContext changed = PatrolContextProvider.contextOf(patrol);
        helper.assertTrue(
                changed != null && changed.epoch() > firstEpoch,
                "Changing the patrol target must advance the patrol epoch");

        Raid raid = new Raid(helper.absolutePos(new BlockPos(4, baseY, 0)), Difficulty.NORMAL);
        patrol.setCurrentRaid(raid);
        patrol.setWave(0);
        PatrolEventContext inRaid = PatrolContextProvider.contextOf(patrol);
        helper.assertTrue(
                inRaid != null && inRaid.activeRaid(),
                "An active raid must be visible on the patrol context");
        helper.assertFalse(
                IllagerAccess.isInPatrolContext(patrol),
                "An active raid must take precedence over the patrol flag");
        patrol.setCurrentRaid(null);
        helper.assertTrue(
                IllagerAccess.isInPatrolContext(patrol),
                "Clearing the raid must restore the patrol context");

        ContextService.onEntityLeave(helper.getLevel(), patrol);
        PatrolEventContext afterLeave = PatrolContextProvider.contextOf(patrol);
        helper.assertTrue(
                afterLeave != null && afterLeave.epoch() == 1,
                "Entity leave cleanup must drop tracked patrol state so the next context starts at epoch 1");

        helper.setBlock(new BlockPos(6, baseY, 1), Blocks.TRIAL_SPAWNER);
        TrialSpawnerBlockEntity spawner = helper.getBlockEntity(
                new BlockPos(6, baseY, 1),
                TrialSpawnerBlockEntity.class);
        Zombie member = helper.spawn(EntityType.ZOMBIE, at(baseY, 6.5D, 1.0D, 1.5D), null);
        optOutOfActivation(helper, member);
        applyTrialMembers(spawner, Set.of(member.getUUID()), 1);
        ContextService.onLevelTick(helper.getLevel());
        TrialMemberContext context = TrialSpawnerContextProvider.memberContextOf(member);
        helper.assertTrue(context != null, "Registered trial spawner must expose its member context");
        helper.assertTrue(
                TrialSpawnerContextProvider.snapshotAt(
                        helper.getLevel(),
                        helper.absolutePos(new BlockPos(6, baseY, 1))) != null,
                "Registered spawner must have a snapshot");

        helper.destroyBlock(new BlockPos(6, baseY, 1));
        ContextService.onLevelTick(helper.getLevel());
        helper.assertTrue(
                TrialSpawnerContextProvider.memberContextOf(member) == null,
                "Removing the spawner block must remove its membership context");
        helper.assertTrue(
                TrialSpawnerContextProvider.snapshotAt(
                        helper.getLevel(),
                        helper.absolutePos(new BlockPos(6, baseY, 1))) == null,
                "Removing the spawner block must drop its snapshot");
        helper.assertTrue(
                ContextService.constraintsFor(member).isEmpty(),
                "Removed spawners must not keep imposing the 45 block constraint");
        helper.succeed();
    }

    private static void endermanMeleeAndTargetState(GameTestHelper helper) {
        int baseY = ENDERMAN_Y;
        fillFloor(helper, baseY, -2, 4, -2, 2);
        EnderMan enderman = helper.spawn(EntityType.ENDERMAN, at(baseY, 0.5D, 1.0D, 0.5D), null);
        Zombie target = spawnZombie(helper, baseY, 1.5D, 0.5D);
        target.setNoAi(true);
        target.getAttribute(Attributes.ARMOR).setBaseValue(0.0D);
        target.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 400, 0));
        disableGoals(enderman);
        disableGoals(target);
        enderman.setTarget(target);
        optOutOfActivation(helper, enderman, target);

        EndermanProfile profile = new EndermanProfile();
        ServerPlayer observer = spawnPlayer(helper, baseY, 3.5D, 1.0D, 0.5D);
        enderman.setTarget(observer);
        observer.lookAt(EntityAnchorArgument.Anchor.EYES, enderman.getEyePosition());
        helper.assertTrue(
                enderman.isBeingStaredBy(observer),
                "Test setup must make the player stare at the enderman");
        helper.assertFalse(
                profile.canActivate(enderman),
                "A player staring within 16 blocks must release the enderman Brain");
        observer.setYRot(observer.getYRot() + 180.0F);
        observer.setXRot(0.0F);
        helper.assertTrue(
                profile.canActivate(enderman),
                "A player looking away must allow the enderman Brain again");
        removePlayer(helper, observer);
        enderman.setTarget(target);

        enderman.setBeingStaredAt();
        Object restoreState = profile.captureTargetRestoreState(enderman);
        int savedChangeTime = enderman.targetChangeTime;
        boolean savedStared = enderman.hasBeenStaredAt();
        // Simulate an old goal stop() clearing the target.
        enderman.setTarget(null);
        helper.assertFalse(enderman.hasBeenStaredAt(), "Clearing the target must reset the stared flag");
        profile.restoreTarget(enderman, target, restoreState);
        helper.assertTrue(
                enderman.getTarget() == target,
                "Restoring the target must reattach the snapshot target");
        helper.assertTrue(
                enderman.targetChangeTime == savedChangeTime,
                "Restoring the target must preserve targetChangeTime");
        helper.assertTrue(
                enderman.hasBeenStaredAt() == savedStared && savedStared,
                "Restoring the target must preserve hasBeenStaredAt");

        EndermanMeleeDriver driver = new EndermanMeleeDriver(enderman);
        driver.start();
        int[] driverTicks = new int[1];
        int[] damageTick = new int[] {-1};
        float initialHealth = target.getHealth();
        helper.onEachTick(() -> {
            driverTicks[0]++;
            driver.tick();
            if (damageTick[0] < 0 && target.getHealth() < initialHealth) {
                damageTick[0] = driverTicks[0];
            }
        });
        float expectedDamage = (float)enderman.getAttributeValue(Attributes.ATTACK_DAMAGE);

        helper.startSequence()
                .thenIdle(15)
                .thenExecute(() -> helper.assertTrue(
                        damageTick[0] < 0,
                        "Enderman melee must not attack in the first 15 ticks"))
                .thenIdle(12)
                .thenExecute(() -> {
                    helper.assertTrue(
                            damageTick[0] >= 20 && damageTick[0] <= 26,
                            "Enderman melee must attack around tick 20, got " + damageTick[0]);
                    helper.assertTrue(
                            Math.abs(initialHealth - target.getHealth() - expectedDamage) < 0.01F,
                            "Enderman melee damage must use the ATTACK_DAMAGE attribute, expected "
                                    + expectedDamage + ", damage "
                                    + (initialHealth - target.getHealth()));
                })
                .thenSucceed();
    }

    private static void blazeAttackPattern(GameTestHelper helper) {
        int baseY = BLAZE_Y;
        fillFloor(helper, baseY, -2, 8, -2, 2);
        Blaze blaze = helper.spawn(EntityType.BLAZE, at(baseY, 0.5D, 2.0D, 0.5D), null);
        blaze.setNoGravity(true);
        ArmorStand target = spawnTarget(helper, baseY, 6.5D, 0.5D);
        disableGoals(blaze);
        blaze.setTarget(target);
        optOutOfActivation(helper, blaze);
        BlazeAttackDriver driver = new BlazeAttackDriver(blaze);
        driver.start();

        // Tick the driver four times per game tick so the full 100 tick pause
        // and the next burst fit inside the default test timeout. The driver
        // only depends on the static arena geometry and the blaze entity state.
        int[] logicalTicks = new int[1];
        int[] fireballTicks = new int[] {-1, -1, -1, -1, -1, -1, -1, -1};
        int[] fireballCount = new int[1];
        helper.onEachTick(() -> {
            for (int step = 0; step < 4; step++) {
                logicalTicks[0]++;
                driver.tick();
                List<SmallFireball> fireballs = helper.getLevel().getEntitiesOfClass(
                        SmallFireball.class,
                        blaze.getBoundingBox().inflate(4.0D),
                        fireball -> fireball.getOwner() == blaze);
                for (SmallFireball fireball : fireballs) {
                    if (fireballCount[0] < fireballTicks.length) {
                        fireballTicks[fireballCount[0]] = logicalTicks[0];
                    }
                    fireballCount[0]++;
                    fireball.discard();
                }
            }
        });

        helper.startSequence()
                .thenIdle(70)
                .thenExecute(() -> {
                    helper.assertTrue(
                            fireballCount[0] == 6,
                            "Two burst windows must spawn six fireballs, got " + fireballCount[0]);
                    helper.assertTrue(
                            fireballTicks[0] == 61
                                    && fireballTicks[1] == 67
                                    && fireballTicks[2] == 73
                                    && fireballTicks[3] == 239
                                    && fireballTicks[4] == 245
                                    && fireballTicks[5] == 251,
                            "Blaze fireballs must follow the 60/6/6/6/100 timing, got "
                                    + fireballTicks[0] + "/" + fireballTicks[1] + "/" + fireballTicks[2]
                                    + " then " + fireballTicks[3] + "/" + fireballTicks[4] + "/"
                                    + fireballTicks[5]);
                })
                .thenSucceed();
    }

    private static void ghastFlightDriver(GameTestHelper helper) {
        int baseY = GHAST_Y;
        fillFloor(helper, baseY, -2, 12, -2, 2);
        Ghast ghast = helper.spawn(EntityType.GHAST, at(baseY, 0.5D, 3.0D, 0.5D), null);
        ghast.setNoGravity(true);
        Zombie target = spawnZombie(helper, baseY, 5.5D, 0.5D);
        target.setNoAi(true);
        target.setInvulnerable(true);
        target.setNoGravity(true);
        disableGoals(ghast);
        ghast.setTarget(target);
        optOutOfActivation(helper, ghast, target);
        GhastFlightDriver driver = new GhastFlightDriver(ghast);

        // Visible, within range and height difference <= 4: no wanted position.
        teleport(helper, target, baseY, 5.5D, 3.0D, 0.5D);
        ghast.getSensing().tick();
        ghast.getMoveControl().setWait();
        driver.tick();
        helper.assertFalse(
                ghast.getMoveControl().hasWanted(),
                "A visible target within 64 blocks and 4 vertical blocks must not request flight");

        // Height difference > 4: request the target hover point.
        teleport(helper, target, baseY, 5.5D, 9.0D, 0.5D);
        ghast.getSensing().tick();
        driver.tick();
        helper.assertTrue(
                ghast.getMoveControl().hasWanted(),
                "A target more than 4 blocks above must request flight");
        helper.assertTrue(
                Math.abs(ghast.getMoveControl().getWantedX() - target.getX()) < 1.0E-6D
                        && Math.abs(ghast.getMoveControl().getWantedY() - (target.getY() + 2.0D)) < 1.0E-6D
                        && Math.abs(ghast.getMoveControl().getWantedZ() - target.getZ()) < 1.0E-6D,
                "The flight target must be the target position plus 2 blocks of hover height");

        // Tall wall blocks line of sight while range and height stay valid.
        teleport(helper, target, baseY, 5.5D, 3.0D, 0.5D);
        for (int x = 2; x <= 4; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = 1; y <= 6; y++) {
                    helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.STONE);
                }
            }
        }
        ghast.getSensing().tick();
        ghast.getMoveControl().setWait();
        driver.tick();
        helper.assertTrue(
                ghast.getMoveControl().hasWanted(),
                "A target without line of sight must request flight, los="
                        + ghast.hasLineOfSight(target) + ", ghast=" + ghast.position()
                        + ", target=" + target.position());

        // Beyond the 64 block fireball range, even with line of sight.
        for (int x = 2; x <= 4; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int y = 1; y <= 6; y++) {
                    helper.setBlock(new BlockPos(x, baseY + y, z), Blocks.AIR);
                }
            }
        }
        teleport(helper, target, baseY, 70.5D, 3.0D, 0.5D);
        ghast.getSensing().tick();
        ghast.getMoveControl().setWait();
        driver.tick();
        helper.assertTrue(
                ghast.getMoveControl().hasWanted(),
                "A target beyond 64 blocks must request flight");

        // MobMind widens the Ghast's vertical target filter from 4 to 16
        // blocks while the Ghast profile is enabled. Keep the test follow
        // range small so players from other concurrent tests cannot be picked.
        ServerPlayer player = spawnPlayer(helper, baseY, 8.5D, 13.0D, 0.5D);
        player.getAbilities().invulnerable = false;
        Ghast nearGhast = helper.spawn(EntityType.GHAST, at(baseY, 0.5D, 3.0D, 0.5D), null);
        nearGhast.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(25.0D);
        nearGhast.setNoAi(true);
        optOutOfActivation(helper, nearGhast);
        nearGhast.getSensing().tick();
        for (int attempt = 0; attempt < 100 && nearGhast.getTarget() == null; attempt++) {
            nearGhast.targetSelector.tick();
        }
        helper.assertTrue(
                nearGhast.getTarget() == player,
                "A player 10 blocks above the Ghast must be targeted with the widened 16 block filter");
        nearGhast.discard();

        movePlayer(helper, player, baseY, 8.5D, 25.0D, 0.5D);
        Ghast farGhast = helper.spawn(EntityType.GHAST, at(baseY, 0.5D, 3.0D, 0.5D), null);
        farGhast.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(25.0D);
        farGhast.setNoAi(true);
        optOutOfActivation(helper, farGhast);
        farGhast.getSensing().tick();
        for (int attempt = 0; attempt < 100; attempt++) {
            farGhast.targetSelector.tick();
        }
        helper.assertTrue(
                farGhast.getTarget() == null,
                "A player 22 blocks above the Ghast must remain outside the widened 16 block filter");
        farGhast.discard();
        removePlayer(helper, player);
        helper.succeed();
    }

    private static void compositeRavagerRiderMoves(GameTestHelper helper) {
        int baseY = RAVAGER_MOVE_Y;
        fillFloor(helper, baseY, -12, 20, -6, 10);
        Ravager ravager = helper.spawn(EntityType.RAVAGER, at(baseY, 0.5D, 1.0D, 0.5D), EntitySpawnReason.EVENT);
        Pillager rider = helper.spawn(EntityType.PILLAGER, at(baseY, 0.5D, 1.0D, 0.5D), EntitySpawnReason.EVENT);
        rider.startRiding(ravager, true, true);
        double[] wanderStart = new double[2];
        double[] targetStart = new double[2];
        Villager[] villagerRef = new Villager[1];

        helper.startSequence()
                .thenIdle(4)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.absorbsMovement(rider),
                            "The ravager rider must be absorbed while the mount owns movement");
                    helper.assertFalse(
                            ravager.hasControllingPassenger(),
                            "The active ravager mount must expose no controlling passenger to its own movement goals");
                    RandomStrollGoal stroll = null;
                    for (var wrapped : ravager.goalSelector.getAvailableGoals()) {
                        if (wrapped.getGoal() instanceof RandomStrollGoal goal) {
                            stroll = goal;
                            break;
                        }
                    }
                    helper.assertTrue(stroll != null, "The ravager must retain its vanilla random stroll goal");
                    stroll.trigger();
                    wanderStart[0] = ravager.getX();
                    wanderStart[1] = ravager.getZ();
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    double moved = Math.sqrt(ravager.distanceToSqr(
                            wanderStart[0],
                            ravager.getY(),
                            wanderStart[1]));
                    helper.assertTrue(
                            moved > 0.2D,
                            "The ravager mount must wander when it has no target, moved " + moved);
                    helper.assertTrue(rider.getVehicle() == ravager, "The rider must remain mounted");
                    Villager villager = helper.spawn(
                            EntityType.VILLAGER,
                            at(baseY, 19.5D, 1.0D, 9.5D),
                            EntitySpawnReason.STRUCTURE);
                    villager.setNoAi(true);
                    villager.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200.0D);
                    villager.setHealth(200.0F);
                    villagerRef[0] = villager;
                    targetStart[0] = ravager.getX();
                    targetStart[1] = ravager.getZ();
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ravager.getTarget() == villagerRef[0],
                            "The ravager must select the nearby villager target");
                    double moved = Math.sqrt(ravager.distanceToSqr(
                            targetStart[0],
                            ravager.getY(),
                            targetStart[1]));
                    helper.assertTrue(
                            moved > 0.5D,
                            "The ravager mount must move toward its target, moved " + moved
                                    + ", mountTarget=" + ravager.getTarget()
                                    + ", riderTarget=" + rider.getTarget()
                                    + ", start=" + targetStart[0] + "," + targetStart[1]
                                    + ", end=" + ravager.getX() + "," + ravager.getZ());
                    helper.assertTrue(rider.getVehicle() == ravager, "The rider must remain mounted");
                })
                .thenSucceed();
    }

    private static void bossEnhancementAndWither(GameTestHelper helper) {
        int baseY = BOSS_Y;
        var rules = helper.getLevel().getGameRules();
        helper.assertTrue(
                BossRules.BOSS_ENHANCEMENT != null
                        && BossRules.WITHER_MAX_HEALTH != null
                        && BossRules.ENDER_DRAGON_MAX_HEALTH != null,
                "The D-32 game rules must be registered");
        boolean previousEnhance = rules.get(BossRules.BOSS_ENHANCEMENT);
        int previousWitherHealth = rules.get(BossRules.WITHER_MAX_HEALTH);
        int previousDragonHealth = rules.get(BossRules.ENDER_DRAGON_MAX_HEALTH);
        boolean previousWitherAi = MobMindConfig.ENABLE_WITHER_BOSS_AI.getAsBoolean();
        WitherBoss wither = null;
        EnderDragon dragon = null;
        // The GameTest world persists between runs; clear the obstruction
        // fixture from any interrupted earlier run before the line-of-sight
        // scan is exercised.
        clearWitherObstruction(helper, baseY);
        try {
            rules.set(BossRules.BOSS_ENHANCEMENT, false, helper.getLevel().getServer());
            MobMindConfig.ENABLE_WITHER_BOSS_AI.set(true);
            rules.set(BossRules.WITHER_MAX_HEALTH, 700, helper.getLevel().getServer());
            rules.set(BossRules.ENDER_DRAGON_MAX_HEALTH, 900, helper.getLevel().getServer());

            wither = helper.spawn(
                    EntityType.WITHER,
                    at(baseY, 0.5D, 3.0D, 0.5D),
                    EntitySpawnReason.COMMAND);
            wither.setNoAi(true);
            BossEnhancement.ensureApplied(wither);
            helper.assertTrue(
                    wither.getAttributeValue(Attributes.MAX_HEALTH) == 300.0D,
                    "D-32 disabled must keep the vanilla wither max health 300");
            rules.set(BossRules.BOSS_ENHANCEMENT, true, helper.getLevel().getServer());
            BossEnhancement.ensureApplied(wither);
            helper.assertTrue(
                    Math.abs(wither.getAttributeValue(Attributes.MAX_HEALTH) - 700.0D) < 1.0E-6D,
                    "D-32 enabled must set the configured wither max health base to 700");
            helper.assertTrue(
                    wither.getHealth() == 700.0F,
                    "D-32 enabled must move a full wither to its new full health");
            wither.setHealth(123.0F);
            rules.set(BossRules.WITHER_MAX_HEALTH, 800, helper.getLevel().getServer());
            BossEnhancement.ensureApplied(wither);
            helper.assertTrue(
                    Math.abs(wither.getAttributeValue(Attributes.MAX_HEALTH) - 800.0D) < 1.0E-6D
                            && wither.getHealth() == 123.0F,
                    "D-32 must not heal or rescale a damaged existing wither");
            rules.set(BossRules.WITHER_MAX_HEALTH, 700, helper.getLevel().getServer());
            BossEnhancement.ensureApplied(wither);
            wither.setHealth(wither.getMaxHealth());

            WitherBoss freshWither = helper.spawn(
                    EntityType.WITHER,
                    at(baseY, -10.0D, 3.0D, 0.5D),
                    EntitySpawnReason.COMMAND);
            freshWither.setNoAi(true);
            helper.assertTrue(
                    Math.abs(freshWither.getAttributeValue(Attributes.MAX_HEALTH) - 700.0D) < 1.0E-6D
                            && freshWither.getHealth() == 700.0F,
                    "D-32 must start a newly spawned wither at its full configured health");
            freshWither.discard();

            dragon = helper.spawn(
                    EntityType.ENDER_DRAGON,
                    at(baseY, 20.0D, 10.0D, 0.5D),
                    EntitySpawnReason.COMMAND);
            dragon.setNoAi(true);
            helper.assertTrue(
                    Math.abs(dragon.getAttributeValue(Attributes.MAX_HEALTH) - 900.0D) < 1.0E-6D,
                    "D-32 enabled must set the configured dragon max health base to 900 on join");
            helper.assertTrue(
                    dragon.getHealth() == 900.0F,
                    "D-32 must start a newly spawned dragon at its full configured health");
            rules.set(BossRules.BOSS_ENHANCEMENT, false, helper.getLevel().getServer());
            BossEnhancement.ensureApplied(dragon);
            helper.assertTrue(
                    dragon.getAttributeValue(Attributes.MAX_HEALTH) == 200.0D,
                    "D-32 disabled must restore the vanilla dragon max health 200");
            helper.assertTrue(
                    dragon.getHealth() == 200.0F,
                    "D-32 restoring the vanilla max must clamp the dragon's current health");

            ArmorStand first = helper.spawn(
                    EntityType.ARMOR_STAND,
                    at(baseY, 0.5D, 3.0D, 5.5D),
                    EntitySpawnReason.COMMAND);
            ArmorStand second = helper.spawn(
                    EntityType.ARMOR_STAND,
                    at(baseY, 2.5D, 3.0D, 5.5D),
                    EntitySpawnReason.COMMAND);
            ArmorStand third = helper.spawn(
                    EntityType.ARMOR_STAND,
                    at(baseY, -1.5D, 3.0D, 5.5D),
                    EntitySpawnReason.COMMAND);

            WitherChoreographer.clearState(wither);
            wither.setTarget(first);
            wither.setAlternativeTarget(1, 0);
            wither.setAlternativeTarget(2, second.getId());
            List<LivingEntity> preferred = WitherChoreographer.filterSideCandidates(
                    wither, 1, List.of(first, second, third));
            helper.assertTrue(
                    preferred.size() == 1 && preferred.get(0) == third,
                    "D-31 side-head spread must avoid both the other side head and the main target");
            List<LivingEntity> fallback = WitherChoreographer.filterSideCandidates(
                    wither, 1, List.of(first, second));
            helper.assertTrue(
                    fallback.size() == 1 && fallback.get(0) == first,
                    "D-31 side-head spread must fall back to avoiding the other side head");

            WitherChoreographer.clearState(wither);
            wither.setTarget(first);
            wither.setAlternativeTarget(1, second.getId());
            wither.setAlternativeTarget(2, third.getId());
            int tick = wither.tickCount;
            WitherChoreographer.onMainHeadFired(wither, first, tick, 0, tick + 2, tick + 8);
            helper.assertTrue(
                    WitherChoreographer.isComboActive(wither, tick),
                    "D-31 focus window must open when both side heads are due inside the window");
            helper.assertTrue(
                    wither.getAlternativeTarget(1) == first.getId()
                            && wither.getAlternativeTarget(2) == first.getId(),
                    "D-31 focus window must temporarily focus both side heads on the main target");
            WitherChoreographer.onSideHeadFired(wither, 0);
            WitherChoreographer.onSideHeadFired(wither, 1);
            helper.assertTrue(
                    wither.getAlternativeTarget(1) == second.getId()
                            && wither.getAlternativeTarget(2) == third.getId(),
                    "D-31 side-head focus must restore the pre-window targets after firing");
            WitherChoreographer.onServerAiEnd(wither, tick + 11, 0);
            helper.assertFalse(
                    WitherChoreographer.isComboActive(wither, tick + 11),
                    "D-31 focus window must end after the alignment window");

            WitherChoreographer.clearState(wither);
            wither.setAlternativeTarget(1, 0);
            wither.setAlternativeTarget(2, 0);
            int lateTick = wither.tickCount;
            WitherChoreographer.onMainHeadFired(wither, first, lateTick, 0, lateTick + 20, lateTick + 2);
            helper.assertFalse(
                    WitherChoreographer.isComboActive(wither, lateTick),
                    "D-31 must not open a focus window when either side head is outside the window");

            WitherChoreographer.onSuccessfulHurt(wither);
            helper.assertTrue(
                    WitherChoreographer.isHurtResponsePending(wither),
                    "D-31 must remember one hurt response for the next qualified focus");
            WitherChoreographer.onMainHeadFired(
                    wither, first, lateTick, 0, lateTick + 1, lateTick + 1);
            helper.assertTrue(
                    WitherChoreographer.isComboActive(wither, lateTick),
                    "D-31 hurt response must still use the legal main target");
            helper.assertFalse(
                    WitherChoreographer.isHurtResponsePending(wither),
                    "D-31 hurt response must be consumed by the next qualified focus");
            WitherChoreographer.clearState(wither);

            // Exercise the real customServerAiStep scan so the mixin local
            // (the side-head index) and the preference filter are covered.
            // Vanilla's wither_friends tag contains #undead, and ArmorStand's
            // attackable() is false, so use attackable non-undead targets.
            var pigOne = helper.spawn(
                    EntityType.PIG,
                    at(baseY, -2.5D, 3.0D, 9.0D),
                    EntitySpawnReason.COMMAND);
            var pigTwo = helper.spawn(
                    EntityType.PIG,
                    at(baseY, 0.5D, 3.0D, 9.0D),
                    EntitySpawnReason.COMMAND);
            var pigThree = helper.spawn(
                    EntityType.PIG,
                    at(baseY, 3.5D, 3.0D, 9.0D),
                    EntitySpawnReason.COMMAND);
            var pigFour = helper.spawn(
                    EntityType.PIG,
                    at(baseY, 6.5D, 3.0D, 9.0D),
                    EntitySpawnReason.COMMAND);
            pigOne.setNoAi(true);
            pigTwo.setNoAi(true);
            pigThree.setNoAi(true);
            pigFour.setNoAi(true);
            wither.targetSelector.removeAllGoals(goal -> true);
            wither.setTarget(pigOne);
            wither.setAlternativeTarget(1, 0);
            wither.setAlternativeTarget(2, 0);
            wither.setNoAi(false);
            wither.tick();
            wither.setNoAi(true);
            int sideOne = wither.getAlternativeTarget(1);
            int sideTwo = wither.getAlternativeTarget(2);
            helper.assertTrue(
                    sideOne > 0 && sideOne != pigOne.getId()
                            && sideTwo > 0 && sideTwo != pigOne.getId(),
                    "D-31 side heads must not both duplicate the main target on a real vanilla scan");
            helper.assertTrue(
                    sideOne != sideTwo,
                    "D-31 side heads must spread across the remaining legal targets");
            pigOne.discard();
            pigTwo.discard();
            pigThree.discard();
            pigFour.discard();
            WitherChoreographer.clearState(wither);

            for (int x = -2; x <= 2; x++) {
                for (int y = 1; y <= 6; y++) {
                    helper.setBlock(new BlockPos(x, baseY + y, 3), Blocks.STONE);
                }
            }
            wither.setTarget(first);
            helper.assertFalse(
                    wither.hasLineOfSight(first),
                    "The D-31 obstruction fixture must block the wither's line of sight");
            WitherChoreographer.prepareBreakAim(wither, 20, 0);
            helper.assertTrue(
                    WitherChoreographer.breakAim(wither) != null,
                    "D-31 obstruction approach must aim at a breakable block while the vanilla window is active");
            WitherChoreographer.prepareBreakAim(wither, 0, 0);
            helper.assertTrue(
                    WitherChoreographer.breakAim(wither) == null,
                    "D-31 obstruction approach must be inactive without a real hurt break window");
            wither.getAttribute(Attributes.MAX_HEALTH).setBaseValue(450.0D);
            BossEnhancement.ensureApplied(wither);
            helper.assertTrue(
                    wither.getAttributeValue(Attributes.MAX_HEALTH) == 450.0D,
                    "D-32 must not overwrite an external max-health base change while the rule value is unchanged");
        } finally {
            if (wither != null) {
                WitherChoreographer.clearState(wither);
                wither.discard();
            }
            if (dragon != null) {
                DragonChoreographer.clearState(dragon);
                dragon.discard();
            }
            clearWitherObstruction(helper, baseY);
            rules.set(BossRules.BOSS_ENHANCEMENT, previousEnhance, helper.getLevel().getServer());
            rules.set(BossRules.WITHER_MAX_HEALTH, previousWitherHealth, helper.getLevel().getServer());
            rules.set(BossRules.ENDER_DRAGON_MAX_HEALTH, previousDragonHealth, helper.getLevel().getServer());
            MobMindConfig.ENABLE_WITHER_BOSS_AI.set(previousWitherAi);
        }
        helper.succeed();
    }

    private static void clearWitherObstruction(GameTestHelper helper, int baseY) {
        for (int x = -2; x <= 2; x++) {
            for (int y = 1; y <= 6; y++) {
                helper.setBlock(new BlockPos(x, baseY + y, 3), Blocks.AIR);
            }
        }
    }

    private static void dragonBossChoreography(GameTestHelper helper) {
        int baseY = DRAGON_BOSS_Y;
        fillFloor(helper, baseY, -2, 12, -2, 6);
        boolean previousDragonAi = MobMindConfig.ENABLE_ENDER_DRAGON_BOSS_AI.getAsBoolean();
        EnderDragon dragon = null;
        ServerPlayer firstPlayer = null;
        ServerPlayer secondPlayer = null;
        try {
            MobMindConfig.ENABLE_ENDER_DRAGON_BOSS_AI.set(true);
            dragon = helper.spawn(
                    EntityType.ENDER_DRAGON,
                    at(baseY, 0.5D, 10.0D, 0.5D),
                    EntitySpawnReason.COMMAND);
            dragon.setNoAi(true);
            firstPlayer = spawnPlayer(helper, baseY, 5.0D, 10.0D, 0.5D);
            secondPlayer = spawnPlayer(helper, baseY, 5.0D, 10.0D, 3.5D);
            // The GameTest mock player reports CREATIVE; clear only the ability
            // flag so the vanilla target legality test sees a normal legal player.
            firstPlayer.getAbilities().invulnerable = false;
            secondPlayer.getAbilities().invulnerable = false;

            DragonChoreographer.clearState(dragon);
            LivingEntity chosen = DragonChoreographer.preferredMainTarget(dragon, firstPlayer);
            helper.assertTrue(
                    chosen == firstPlayer || chosen == secondPlayer,
                    "D-30 main target must be one of the legal players");
            DragonChoreographer.onDragonHurt(
                    dragon, dragon.damageSources().playerAttack(firstPlayer));
            helper.assertTrue(
                    DragonChoreographer.isHurtPending(dragon),
                    "D-30 must remember a player hurt for the next target selection");
            LivingEntity hurtChoice = DragonChoreographer.preferredMainTarget(dragon, secondPlayer);
            helper.assertTrue(
                    hurtChoice == firstPlayer,
                    "D-30 hurt response must prefer the attacking legal player");
            helper.assertFalse(
                    DragonChoreographer.isHurtPending(dragon),
                    "D-30 hurt response must be consumed by the next target selection");

            EnderDragonPhaseManager manager = dragon.getPhaseManager();
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);
            DragonChoreographer.clearState(dragon);
            manager.setPhase(EnderDragonPhase.STRAFE_PLAYER);
            DragonStrafePlayerPhase strafe =
                    manager.getPhase(EnderDragonPhase.STRAFE_PLAYER);
            strafe.setTarget(firstPlayer);
            helper.assertTrue(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 entering the vanilla strafe opportunity must start a window");
            helper.assertTrue(
                    DragonChoreographer.currentRecipe(dragon)
                            == DragonChoreographer.Recipe.STRAFE_WINDOW,
                    "D-30 first recipe in rotation must be the multi-shot strafe window");
            int realStrafTicks = 0;
            while (DragonChoreographer.shotsFired(dragon) == 0 && realStrafTicks < 20) {
                int realTargetId = DragonChoreographer.currentTargetId(dragon);
                Entity realTarget = dragon.level().getEntity(realTargetId);
                if (realTarget instanceof LivingEntity living) {
                    faceDragonAt(dragon, living);
                }
                strafe.doServerTick(helper.getLevel());
                realStrafTicks++;
            }
            helper.assertTrue(
                    DragonChoreographer.shotsFired(dragon) >= 1
                            && manager.getCurrentPhase().getPhase() == EnderDragonPhase.STRAFE_PLAYER,
                    "D-30 a real vanilla strafe tick must fire through the post-shot hook and keep the phase");
            int calls = 0;
            while (DragonChoreographer.isWindowActive(dragon) && calls < 5) {
                int targetId = DragonChoreographer.currentTargetId(dragon);
                Entity entity = dragon.level().getEntity(targetId);
                helper.assertTrue(
                        entity instanceof LivingEntity,
                        "D-30 window target must remain a live entity");
                boolean original = DragonChoreographer.handleStrafeFire(
                        dragon,
                        strafe,
                        (LivingEntity) entity,
                        manager,
                        dragon.tickCount);
                calls++;
                if (original) {
                    break;
                }
            }
            helper.assertTrue(
                    calls <= DragonChoreographer.MAX_WINDOW_SHOTS,
                    "D-30 must never fire more than three shots in one window");
            helper.assertFalse(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 strafe window must end at its cap");
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);

            DragonChoreographer.onHoldingOpportunity(dragon, dragon.tickCount);
            helper.assertTrue(
                    DragonChoreographer.currentRecipe(dragon)
                            == DragonChoreographer.Recipe.OVERFLIGHT,
                    "D-30 completed holding opportunity must advance to overflight breath");
            helper.assertTrue(
                    manager.getCurrentPhase().getPhase() == EnderDragonPhase.STRAFE_PLAYER,
                    "D-30 proactive recipe B must reuse the vanilla strafe phase");
            int targetId = DragonChoreographer.currentTargetId(dragon);
            Entity overflightTarget = dragon.level().getEntity(targetId);
            boolean overflightOriginal = DragonChoreographer.handleStrafeFire(
                    dragon,
                    strafe,
                    (LivingEntity) overflightTarget,
                    manager,
                    dragon.tickCount);
            helper.assertFalse(
                    overflightOriginal,
                    "D-30 overflight must stay in the vanilla strafe phase after its opening fireball");
            helper.assertTrue(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 overflight must remain an active recipe");
            helper.assertTrue(
                    DragonChoreographer.flyTargetOverride(dragon) != null,
                    "D-30 overflight must expose a legal vanilla-flight waypoint");
            int overflightTick = dragon.tickCount;
            EnderDragon cloudOwner = dragon;
            // The test drives the choreography without a live dragon AI tick,
            // so refresh the head part position for the cloud drop search.
            dragon.head.setPos(dragon.getX(), dragon.getY() + 6.0D, dragon.getZ());
            helper.assertTrue(
                    DragonChoreographer.shouldHandleStrafeTick(
                            dragon,
                            helper.getLevel(),
                            (LivingEntity) overflightTarget,
                            overflightTick),
                    "D-30 overflight tick must be handled by the choreography");
            helper.assertTrue(
                    DragonChoreographer.overflightCloudsSpawned(dragon) == 1,
                    "D-30 must spawn the first breath cloud within 8 horizontal blocks");
            long firstClouds = helper.getLevel()
                    .getEntitiesOfClass(
                            AreaEffectCloud.class,
                            overflightTarget.getBoundingBox().inflate(16.0D))
                    .stream()
                    .filter(cloud -> {
                        if (cloud.getOwner() != cloudOwner) {
                            return false;
                        }
                        double dx = cloud.getX() - overflightTarget.getX();
                        double dz = cloud.getZ() - overflightTarget.getZ();
                        return dx * dx + dz * dz <= 25.0D;
                    })
                    .count();
            helper.assertTrue(
                    firstClouds == 1L,
                    "D-30 first breath cloud must drop at the target horizontal position");
            Vec3 passDelta = new Vec3(
                    overflightTarget.getX() - dragon.getX(),
                    0.0D,
                    overflightTarget.getZ() - dragon.getZ());
            Vec3 passDirection = passDelta.lengthSqr() > 1.0E-4D
                    ? passDelta.normalize()
                    : new Vec3(0.0D, 0.0D, 1.0D);
            dragon.setPos(
                    overflightTarget.getX() + passDirection.x * 2.0D,
                    dragon.getY(),
                    overflightTarget.getZ() + passDirection.z * 2.0D);
            helper.assertTrue(
                    DragonChoreographer.shouldHandleStrafeTick(
                            dragon,
                            helper.getLevel(),
                            (LivingEntity) overflightTarget,
                            overflightTick + 10),
                    "D-30 overflight tick after passing the target must be handled");
            helper.assertTrue(
                    DragonChoreographer.overflightCloudsSpawned(dragon) == 2,
                    "D-30 must spawn the second breath cloud after passing the target");
            long bothClouds = helper.getLevel()
                    .getEntitiesOfClass(
                            AreaEffectCloud.class,
                            overflightTarget.getBoundingBox().inflate(16.0D))
                    .stream()
                    .filter(cloud -> {
                        if (cloud.getOwner() != cloudOwner) {
                            return false;
                        }
                        double dx = cloud.getX() - overflightTarget.getX();
                        double dz = cloud.getZ() - overflightTarget.getZ();
                        return dx * dx + dz * dz <= 25.0D;
                    })
                    .count();
            helper.assertTrue(
                    bothClouds == 2L,
                    "D-30 both breath clouds must drop at the target horizontal position");
            long droppedClouds = helper.getLevel()
                    .getEntitiesOfClass(
                            AreaEffectCloud.class,
                            overflightTarget.getBoundingBox().inflate(16.0D))
                    .stream()
                    .filter(cloud -> cloud.getOwner() == cloudOwner)
                    .filter(cloud -> cloud.getY() < overflightTarget.getY() - 5.0D)
                    .count();
            helper.assertTrue(
                    droppedClouds == 2L,
                    "D-30 breath clouds must drop to the ground while the dragon is 10 blocks above the target");
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);

            DragonChoreographer.onHoldingOpportunity(dragon, dragon.tickCount);
            helper.assertTrue(
                    DragonChoreographer.currentRecipe(dragon)
                            == DragonChoreographer.Recipe.FIREBALL_CHARGE,
                    "D-30 completed holding opportunity must advance to fireball-then-charge");
            targetId = DragonChoreographer.currentTargetId(dragon);
            Entity chargeTarget = dragon.level().getEntity(targetId);
            boolean chargeOriginal = DragonChoreographer.handleStrafeFire(
                    dragon,
                    strafe,
                    (LivingEntity) chargeTarget,
                    manager,
                    dragon.tickCount);
            helper.assertFalse(
                    chargeOriginal,
                    "D-30 fireball-then-charge must replace the post-shot holding transition");
            helper.assertTrue(
                    manager.getCurrentPhase().getPhase() == EnderDragonPhase.CHARGING_PLAYER,
                    "D-30 fireball-then-charge must enter the vanilla charging phase");
            helper.assertFalse(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 recipe state must clear when charging starts");
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);

            DragonChoreographer.onHoldingOpportunity(dragon, dragon.tickCount);
            helper.assertTrue(
                    DragonChoreographer.currentRecipe(dragon)
                            == DragonChoreographer.Recipe.SWEEP,
                    "D-30 completed holding opportunity must advance to wing sweep");
            helper.assertTrue(
                    DragonChoreographer.flyTargetOverride(dragon) != null,
                    "D-30 wing sweep must expose a legal vanilla-flight waypoint");
            manager.setPhase(EnderDragonPhase.HOLDING_PATTERN);

            manager.setPhase(EnderDragonPhase.STRAFE_PLAYER);
            strafe.setTarget(firstPlayer);
            helper.assertTrue(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 must allow a new window after the holding cycle resets");
            MobMindConfig.ENABLE_ENDER_DRAGON_BOSS_AI.set(false);
            boolean handled = DragonChoreographer.shouldHandleStrafeTick(
                    dragon, helper.getLevel(), null, dragon.tickCount);
            helper.assertTrue(
                    handled,
                    "D-30 disabling mid-window must stop the active window immediately");
            helper.assertFalse(
                    DragonChoreographer.isWindowActive(dragon),
                    "D-30 disabling must clear the transient recipe");
            helper.assertTrue(
                    manager.getCurrentPhase().getPhase() == EnderDragonPhase.HOLDING_PATTERN,
                    "D-30 disabled window must return to vanilla holding");
        } finally {
            if (dragon != null) {
                DragonChoreographer.clearState(dragon);
                dragon.discard();
            }
            if (firstPlayer != null) {
                removePlayer(helper, firstPlayer);
            }
            if (secondPlayer != null) {
                removePlayer(helper, secondPlayer);
            }
            MobMindConfig.ENABLE_ENDER_DRAGON_BOSS_AI.set(previousDragonAi);
        }
        helper.succeed();
    }

    private static void faceDragonAt(EnderDragon dragon, LivingEntity target) {
        double dx = target.getX() - dragon.getX();
        double dz = target.getZ() - dragon.getZ();
        dragon.setYRot((float) (Math.atan2(dx, -dz) * 180.0D / Math.PI));
        dragon.setYHeadRot(dragon.getYRot());
    }

    private static void applyTrialMembers(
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
