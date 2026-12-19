package com.xiaofusu.modmind.gametest;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;
import com.xiaofusu.modmind.ai.ActivationEngine;
import com.xiaofusu.modmind.ai.context.ContextConstraint;
import com.xiaofusu.modmind.ai.context.ContextService;
import com.xiaofusu.modmind.ai.context.PatrolContextProvider;
import com.xiaofusu.modmind.ai.context.PatrolEventContext;
import com.xiaofusu.modmind.ai.context.RaidContextProvider;
import com.xiaofusu.modmind.ai.context.RaidEventContext;
import com.xiaofusu.modmind.ai.context.TrialMemberContext;
import com.xiaofusu.modmind.ai.context.TrialSpawnerContextProvider;
import com.xiaofusu.modmind.ai.driver.SpearUseDriver;
import com.xiaofusu.modmind.ai.illager.IllagerAccess;
import com.xiaofusu.modmind.composite.CompositeControl;
import com.xiaofusu.modmind.nativeai.BreezeNativeProfile;
import com.xiaofusu.modmind.nativeai.NativeBrainContext;
import com.xiaofusu.modmind.nativeai.NativeBrainProfile;
import com.xiaofusu.modmind.nativeai.NativeBrainProfiles;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.camel.CamelHusk;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.nautilus.ZombieNautilus;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.skeleton.Parched;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.KineticWeapon;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

/**
 * Code-registered GameTests for the MobMind acceptance backlog.
 *
 * <p>NeoForge/Minecraft 1.21.11 registers tests through the test instance
 * registry rather than the removed annotation path. The direct test instance
 * keeps each test function self-contained and does not add a test function to
 * the vanilla registry.</p>
 */
public final class MobMindGameTests {
    private static final String CREATE_STRUCTURE = "empty";

    private MobMindGameTests() {
    }

    public static void register(RegisterGameTestsEvent event) {
        Identifier environmentId = Identifier.fromNamespaceAndPath(MobMind.MODID, "gametest_default");
        Holder<TestEnvironmentDefinition> environment = event.registerEnvironment(
                environmentId,
                new TestEnvironmentDefinition.AllOf());
        TestData<Holder<TestEnvironmentDefinition>> data = new TestData<>(
                environment,
                Identifier.withDefaultNamespace(CREATE_STRUCTURE),
                200,
                1,
                true);
        Identifier optimizationEnvironmentId = Identifier.fromNamespaceAndPath(
                MobMind.MODID,
                "gametest_optimization");
        Holder<TestEnvironmentDefinition> optimizationEnvironment = event.registerEnvironment(
                optimizationEnvironmentId,
                new TestEnvironmentDefinition.AllOf());
        TestData<Holder<TestEnvironmentDefinition>> optimizationData = new TestData<>(
                optimizationEnvironment,
                Identifier.withDefaultNamespace(CREATE_STRUCTURE),
                200,
                1,
                true);

        registerTest(event, data, "context_constraint_math", MobMindGameTests::contextConstraintMath);
        registerTest(event, data, "patrol_provider_epoch", MobMindGameTests::patrolProviderEpoch);
        registerTest(event, data, "raid_provider_leader", MobMindGameTests::raidProviderLeader);
        registerTest(event, data, "trial_provider_membership", MobMindGameTests::trialProviderMembership);
        registerTest(event, data, "trial_provider_ambiguity", MobMindGameTests::trialProviderAmbiguity);
        registerTest(event, data, "breeze_trial_context", MobMindGameTests::breezeTrialContext);
        registerTest(event, data, "native_overlay_gate", MobMindGameTests::nativeOverlayGate);
        registerTest(event, data, "activation_trial_constraints", MobMindGameTests::activationTrialConstraints);
        registerTest(event, data, "context_constraint_guard", MobMindGameTests::contextConstraintGuard);
        registerTest(event, data, "composite_chicken_speed", MobMindGameTests::compositeChickenSpeed);
        registerTest(event, data, "composite_spider_ownership", MobMindGameTests::compositeSpiderOwnership);
        registerTest(event, data, "composite_ravager_ownership", MobMindGameTests::compositeRavagerOwnership);
        registerTest(event, data, "composite_camel_caravan", MobMindGameTests::compositeCamelCaravan);
        registerTest(event, data, "composite_nautilus_target", MobMindGameTests::compositeNautilusTarget);
        registerTest(event, data, "spear_full_tick_gate", MobMindGameTests::spearFullTickGate);
        MobMindAcceptanceGameTests.register(event, data, optimizationData);
    }

    private static void registerTest(
            RegisterGameTestsEvent event,
            TestData<Holder<TestEnvironmentDefinition>> data,
            String name,
            Consumer<GameTestHelper> action) {
        Identifier testId = Identifier.fromNamespaceAndPath(MobMind.MODID, name);
        Identifier functionId = Identifier.fromNamespaceAndPath(MobMind.MODID, "direct_" + name);
        Consumer<GameTestHelper> wrapped = helper -> {
            forceTestChunks(helper);
            action.accept(helper);
        };
        event.registerTest(testId, new DirectGameTest(functionId, data, wrapped));
    }

    /** Keep the test structure area entity-ticking without depending on other tests' players. */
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

    private static void spearFullTickGate(GameTestHelper helper) {
        int baseY = 400;
        helper.setBlock(new BlockPos(0, baseY, 0), Blocks.STONE);
        helper.setBlock(new BlockPos(3, baseY, 0), Blocks.STONE);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 0, baseY + 1, 0);
        var target = helper.spawn(EntityType.ARMOR_STAND, 3, baseY + 1, 0);
        zombie.goalSelector.removeAllGoals(goal -> true);
        zombie.targetSelector.removeAllGoals(goal -> true);
        zombie.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SPEAR));
        zombie.setTarget(target);

        SpearUseDriver driver = new SpearUseDriver(zombie, 1.0D, 1.0D, 10.0F, 2.0F);
        driver.start();
        KineticWeapon weapon = zombie.getMainHandItem().get(DataComponents.KINETIC_WEAPON);
        helper.assertTrue(weapon != null, "Iron spear must expose kinetic weapon data");
        int reduced = Mth.positiveCeilDiv(weapon.computeDamageUseDuration(), 2);
        int fullTick = (zombie.getId() & 1) == 0 ? 2 : 3;

        zombie.tickCount = fullTick;
        driver.tick();
        helper.assertTrue(zombie.isUsingItem(), "A full AI tick must start the spear charge");
        zombie.tickCount = fullTick + 1;
        for (int index = 0; index < reduced - 1; index++) {
            driver.tick();
        }
        helper.assertTrue(zombie.isUsingItem(), "Half AI ticks must not advance spear engagement");
        driver.stop();
        target.discard();
        zombie.discard();
        helper.succeed();
    }

    private static void contextConstraintMath(GameTestHelper helper) {
        ContextConstraint constraint = new ContextConstraint("test", Vec3.ZERO, 45.0D);
        helper.assertTrue(constraint.allows(44.0D, 0.0D, 0.0D), "Inside the 45 block radius must be allowed");
        helper.assertTrue(constraint.allows(45.0D, 0.0D, 0.0D), "The boundary must be allowed");
        helper.assertFalse(constraint.allows(46.0D, 0.0D, 0.0D), "Outside the 45 block radius must be rejected");
        helper.succeed();
    }

    private static void patrolProviderEpoch(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        Pillager pillager = helper.spawn(EntityType.PILLAGER, 0, 1, 0);
        BlockPos target = helper.absolutePos(new BlockPos(2, 1, 0));
        pillager.setPatrolTarget(target);
        pillager.setPatrolLeader(true);

        PatrolEventContext first = PatrolContextProvider.contextOf(pillager);
        helper.assertTrue(first != null, "Patrolling pillager must expose a patrol context");
        helper.assertTrue(first.patrolling() && first.patrolLeader(), "Patrol flags must be readable");
        helper.assertTrue(target.equals(first.patrolTarget()), "Patrol target must be the vanilla target");
        helper.assertTrue(!first.activeRaid(), "A non-raid patrol must report no active raid");
        int epoch = first.epoch();

        PatrolEventContext unchanged = PatrolContextProvider.contextOf(pillager);
        helper.assertTrue(unchanged != null && unchanged.epoch() == epoch, "Unchanged context must keep its epoch");

        pillager.setPatrolTarget(target.offset(1, 0, 0));
        PatrolEventContext changed = PatrolContextProvider.contextOf(pillager);
        helper.assertTrue(changed != null && changed.epoch() > epoch, "Patrol target change must advance the epoch");
        helper.succeed();
    }

    private static void raidProviderLeader(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        helper.setBlock(1, 0, 0, Blocks.STONE);
        Pillager leader = helper.spawn(EntityType.PILLAGER, 0, 1, 0);
        Pillager member = helper.spawn(EntityType.PILLAGER, 1, 1, 0);

        Raid raid = new Raid(helper.absolutePos(new BlockPos(0, 0, 0)), Difficulty.NORMAL);
        leader.setCurrentRaid(raid);
        leader.setWave(0);
        member.setCurrentRaid(raid);
        member.setWave(0);
        raid.setLeader(0, leader);

        RaidEventContext first = RaidContextProvider.contextOf(member);
        helper.assertTrue(first != null, "Raid member must expose a raid context");
        helper.assertTrue(first.active() && !first.over(), "Synthetic raid is active and not over");
        helper.assertTrue(first.wave() == 0, "Wave must come from the raider");
        helper.assertTrue(first.leader() == leader && first.leaderAlive(), "Leader must come from Raid.getLeader(wave)");
        helper.assertTrue(IllagerAccess.hasUsableRaidContext(member), "A living wave leader is usable context");
        int epoch = first.epoch();

        RaidEventContext unchanged = RaidContextProvider.contextOf(member);
        helper.assertTrue(unchanged != null && unchanged.epoch() == epoch, "Unchanged raid context must keep its epoch");

        raid.removeLeader(0);
        RaidEventContext noLeader = RaidContextProvider.contextOf(member);
        helper.assertTrue(noLeader != null && !noLeader.leaderAlive(), "Missing wave leader must be observable");
        helper.assertTrue(!IllagerAccess.hasUsableRaidContext(member), "Missing leader must release the raid context");
        helper.succeed();
    }

    private static void trialProviderMembership(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.TRIAL_SPAWNER);
        TrialSpawnerBlockEntity spawner = helper.getBlockEntity(
                new BlockPos(0, 0, 0),
                TrialSpawnerBlockEntity.class);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 0, 1, 0);
        applyTrialMembers(spawner, Set.of(zombie.getUUID()), 1);
        ContextService.onLevelTick(helper.getLevel());

        TrialMemberContext context = TrialSpawnerContextProvider.memberContextOf(zombie);
        BlockPos spawnerPos = helper.absolutePos(new BlockPos(0, 0, 0));
        helper.assertTrue(context != null, "A uniquely tracked trial mob must have a member context");
        helper.assertTrue(spawnerPos.equals(context.spawner().spawnerPos()), "Context must expose the spawner position");
        helper.assertTrue(
                context.spawner().currentMobs().contains(zombie.getUUID()),
                "Membership must come from pack().currentMobs()");
        helper.assertTrue(context.maxDistance() == 45.0D, "The hard constraint must use the 45 block safety margin");

        List<ContextConstraint> constraints = ContextService.constraintsFor(zombie);
        helper.assertTrue(constraints.size() == 1, "A unique trial member must have one hard constraint");
        ContextConstraint constraint = constraints.get(0);
        helper.assertTrue("trial_spawner".equals(constraint.eventType()), "Constraint must identify the trial context");
        helper.assertTrue(constraint.radius() == 45.0D, "Constraint radius must be 45");
        helper.assertTrue(
                constraint.center().distanceToSqr(Vec3.atCenterOf(spawnerPos)) < 1.0E-6D,
                "Constraint center must be the spawner block center");
        helper.assertTrue(
                !ContextService.deniesBrainActivation(zombie)
                        && !TrialSpawnerContextProvider.hasAmbiguousMembership(zombie),
                "A unique trial member does not disable the Brain by ambiguity");

        int epoch = context.epoch();
        applyTrialMembers(spawner, Set.of(zombie.getUUID()), 2);
        ContextService.onLevelTick(helper.getLevel());
        TrialMemberContext changed = TrialSpawnerContextProvider.memberContextOf(zombie);
        helper.assertTrue(changed != null && changed.epoch() > epoch, "pack() state change must advance the epoch");

        // The vanilla tracker removes members over 47 blocks; the provider
        // must already hide them even before the next spawner tick.
        Vec3 original = zombie.position();
        zombie.setPos(original.x + 48.0D, original.y, original.z);
        helper.assertTrue(
                TrialSpawnerContextProvider.memberContextOf(zombie) == null,
                "A member beyond the vanilla 47 block tracking range must lose the context");
        helper.assertTrue(
                ContextService.constraintsFor(zombie).isEmpty(),
                "A member beyond range must not keep the hard constraint");
        zombie.setPos(original);

        applyTrialMembers(spawner, Set.of(), 2);
        ContextService.onLevelTick(helper.getLevel());
        helper.assertTrue(
                TrialSpawnerContextProvider.memberContextOf(zombie) == null,
                "Removing the member from currentMobs must remove the context");
        helper.succeed();
    }

    private static void trialProviderAmbiguity(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.TRIAL_SPAWNER);
        helper.setBlock(2, 0, 0, Blocks.TRIAL_SPAWNER);
        TrialSpawnerBlockEntity first = helper.getBlockEntity(
                new BlockPos(0, 0, 0),
                TrialSpawnerBlockEntity.class);
        TrialSpawnerBlockEntity second = helper.getBlockEntity(
                new BlockPos(2, 0, 0),
                TrialSpawnerBlockEntity.class);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 0, 1, 0);
        Set<UUID> members = Set.of(zombie.getUUID());
        applyTrialMembers(first, members, 1);
        applyTrialMembers(second, members, 1);
        ContextService.onLevelTick(helper.getLevel());

        helper.assertTrue(
                TrialSpawnerContextProvider.memberContextOf(zombie) == null,
                "Membership in two loaded spawners must not fabricate an owner");
        helper.assertTrue(
                ContextService.constraintsFor(zombie).isEmpty(),
                "Ambiguous ownership must not impose either spawner's radius");
        helper.assertTrue(
                ContextService.deniesBrainActivation(zombie),
                "Ambiguous ownership must deny Brain activation");

        helper.destroyBlock(new BlockPos(2, 0, 0));
        ContextService.onLevelTick(helper.getLevel());
        helper.assertTrue(
                TrialSpawnerContextProvider.memberContextOf(zombie) != null,
                "Removing the duplicate spawner must restore the unique context");
        helper.succeed();
    }

    private static void breezeTrialContext(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.TRIAL_SPAWNER);
        TrialSpawnerBlockEntity spawner = helper.getBlockEntity(
                new BlockPos(0, 0, 0),
                TrialSpawnerBlockEntity.class);
        Breeze breeze = helper.spawn(EntityType.BREEZE, 0, 1, 0);
        applyTrialMembers(spawner, Set.of(breeze.getUUID()), 1);
        ContextService.onLevelTick(helper.getLevel());

        NativeBrainContext context = NativeBrainContext.capture(breeze);
        helper.assertTrue(context.trialMember() != null, "Native read-only context must expose trial membership");
        helper.assertTrue(
                context.trialMember().spawner().spawnerPos().equals(helper.absolutePos(new BlockPos(0, 0, 0))),
                "Native context must carry spawnerPos");

        NativeBrainProfile profile = NativeBrainProfiles.get(EntityType.BREEZE);
        helper.assertTrue(profile instanceof BreezeNativeProfile, "Breeze must use the native Breeze profile");
        boolean previousOverlay = MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean();
        try {
            MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(false);
            // Read-only context must survive an overlay gate failure.
            helper.assertFalse(
                    profile.canApplyOverlay(breeze, context),
                    "Overlay must stay off while its switch is off");
        } finally {
            MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(previousOverlay);
        }
        helper.succeed();
    }

    private static void nativeOverlayGate(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        helper.setBlock(2, 0, 0, Blocks.STONE);
        helper.setBlock(4, 0, 0, Blocks.STONE);
        Piglin piglin = helper.spawn(EntityType.PIGLIN, 0, 1, 0);
        Hoglin hoglin = helper.spawn(EntityType.HOGLIN, 2, 1, 0);
        Breeze breeze = helper.spawn(EntityType.BREEZE, 4, 1, 0);
        // GameTest runs in the overworld; pin the overworld-zombification flag
        // to the Nether-equivalent state so the gate is tested in isolation.
        piglin.setImmuneToZombification(true);
        hoglin.setImmuneToZombification(true);

        boolean previousOverlay = MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean();
        try {
            MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(true);
            NativeBrainProfile piglinProfile = NativeBrainProfiles.get(EntityType.PIGLIN);
            NativeBrainProfile hoglinProfile = NativeBrainProfiles.get(EntityType.HOGLIN);
            NativeBrainProfile breezeProfile = NativeBrainProfiles.get(EntityType.BREEZE);
            NativeBrainContext piglinContext = NativeBrainContext.capture(piglin);
            NativeBrainContext hoglinContext = NativeBrainContext.capture(hoglin);
            helper.assertTrue(
                    piglinProfile != null
                            && piglinProfile.canApplyOverlay(piglin, piglinContext),
                    "Piglin overlay gate must allow a normal live piglin; overlay="
                            + MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.getAsBoolean()
                            + ", context=" + piglinContext);
            helper.assertTrue(
                    hoglinProfile != null
                            && hoglinProfile.canApplyOverlay(hoglin, hoglinContext),
                    "Hoglin overlay gate must allow a normal live hoglin; context=" + hoglinContext);
            helper.assertFalse(
                    breezeProfile != null
                            && breezeProfile.canApplyOverlay(breeze, NativeBrainContext.capture(breeze)),
                    "Breeze overlay must require a trial context");

            helper.setBlock(-2, 0, 0, Blocks.TRIAL_SPAWNER);
            TrialSpawnerBlockEntity spawner = helper.getBlockEntity(
                    new BlockPos(-2, 0, 0),
                    TrialSpawnerBlockEntity.class);
            applyTrialMembers(spawner, Set.of(breeze.getUUID()), 1);
            ContextService.onLevelTick(helper.getLevel());
            NativeBrainContext trialContext = NativeBrainContext.capture(breeze);
            helper.assertTrue(trialContext.trialMember() != null, "Breeze must receive the trial context");
            helper.assertTrue(
                    breezeProfile != null && breezeProfile.canApplyOverlay(breeze, trialContext),
                    "Breeze overlay must pass its trial, pose and memory gates");
        } finally {
            MobMindConfig.ENABLE_NATIVE_MOVEMENT_OVERLAY.set(previousOverlay);
        }

        helper.succeed();
    }

    @SuppressWarnings("removal")
    private static void activationTrialConstraints(GameTestHelper helper) {
        helper.setBlock(-2, 0, 0, Blocks.TRIAL_SPAWNER);
        helper.setBlock(0, 0, 0, Blocks.STONE);
        helper.setBlock(2, 0, 0, Blocks.STONE);
        helper.setBlock(4, 0, 0, Blocks.STONE);
        helper.setBlock(6, 0, 0, Blocks.STONE);
        Zombie trialMember = helper.spawn(EntityType.ZOMBIE, 0, 1, 0);
        Zombie target = helper.spawn(EntityType.ZOMBIE, 2, 1, 0);
        Zombie control = helper.spawn(EntityType.ZOMBIE, 4, 1, 0);
        EnderMan enderman = helper.spawn(EntityType.ENDERMAN, 6, 1, 0);
        TrialSpawnerBlockEntity spawner = helper.getBlockEntity(
                new BlockPos(-2, 0, 0),
                TrialSpawnerBlockEntity.class);
        applyTrialMembers(spawner, Set.of(trialMember.getUUID(), enderman.getUUID()), 2);
        ContextService.onLevelTick(helper.getLevel());
        trialMember.setTarget(target);
        control.setTarget(target);
        enderman.setTarget(target);

        // A creative mock player is still a non-spectator player for distance
        // and keeps the activation scan eligible; the actual target is a mob.
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BlockPos playerPos = helper.absolutePos(new BlockPos(0, 1, 0));
        player.setPos(playerPos.getX() + 0.5D, playerPos.getY(), playerPos.getZ() + 0.5D);

        helper.startSequence()
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(
                            ActivationEngine.isActive(control),
                            "The non-trial control zombie must be activated by the Brain");
                    helper.assertTrue(
                            ActivationEngine.isActive(trialMember),
                            "A unique trial zombie supported by the movement guard must stay in the Brain");
                    helper.assertFalse(
                            ActivationEngine.isActive(enderman),
                            "Enderman teleport movement is not covered by the guard, so it must stay on vanilla");
                    helper.getLevel().getServer().getPlayerList().remove(player);
                })
                .thenSucceed();
    }

    private static void contextConstraintGuard(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 0, 1, 0);
        Vec3 center = zombie.position().add(-1.0D, 0.0D, 0.0D);
        ContextConstraint constraint = new ContextConstraint("test", center, 1.0D);
        List<ContextConstraint> constraints = List.of(constraint);
        helper.assertTrue(constraint.allows(zombie.position()), "Test setup must start on the boundary");

        zombie.setDeltaMovement(1.5D, 0.0D, 0.0D);
        ContextService.enforceMovementConstraints(zombie, constraints);
        helper.assertTrue(
                zombie.getDeltaMovement().horizontalDistanceSqr() < 1.0E-9D,
                "Pre-travel guard must cancel a velocity that would leave the constraint");

        zombie.setPos(center.x + 2.0D, center.y, center.z);
        ContextService.enforcePositionConstraints(zombie, constraints);
        helper.assertTrue(
                zombie.position().distanceToSqr(center) <= 1.0D + 1.0E-6D,
                "Post-step guard must project an escaped position back onto the boundary");
        helper.succeed();
    }

    private static void compositeChickenSpeed(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        Chicken chicken = helper.spawn(EntityType.CHICKEN, 0, 1, 0, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        Zombie zombie = helper.spawn(EntityType.ZOMBIE, 0, 1, 0, net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        chicken.setChickenJockey(true);
        zombie.setBaby(true);
        zombie.startRiding(chicken, true, true);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(chicken.isChickenJockey(), "Chicken must stay a jockey mount");
                    helper.assertTrue(zombie.getVehicle() == chicken, "Baby zombie must stay mounted");
                    double chickenSpeed = chicken.getAttributeValue(Attributes.MOVEMENT_SPEED);
                    double riderSpeed = zombie.getAttributeValue(Attributes.MOVEMENT_SPEED);
                    helper.assertTrue(
                            CompositeControl.effectiveMovementSpeed(chicken, Attributes.MOVEMENT_SPEED) == riderSpeed,
                            "Chicken jockey speed must come from the controlling zombie; chicken="
                                    + chickenSpeed + ", rider=" + riderSpeed);
                })
                .thenSucceed();
    }

    private static void compositeSpiderOwnership(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        Spider spider = helper.spawn(
                EntityType.SPIDER,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.STRUCTURE);
        Skeleton skeleton = helper.spawn(
                EntityType.SKELETON,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.STRUCTURE);
        skeleton.startRiding(spider, true, true);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.isActiveSpider(spider),
                            "Spider jockey must be recognized as an active composite");
                    helper.assertTrue(
                            CompositeControl.absorbsMovement(skeleton),
                            "The skeleton rider's movement must be absorbed by the spider mount");
                    helper.assertTrue(
                            spider.getControllingPassenger() == skeleton,
                            "The skeleton must control the spider");
                })
                .thenSucceed();
    }

    private static void compositeRavagerOwnership(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        Ravager ravager = helper.spawn(
                EntityType.RAVAGER,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.EVENT);
        Pillager rider = helper.spawn(
                EntityType.PILLAGER,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.EVENT);
        rider.startRiding(ravager, true, true);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.absorbsMovement(rider),
                            "Ravager rider movement must be absorbed while the mount owns movement");
                    helper.assertTrue(
                            ravager.getControllingPassenger() == rider,
                            "Pillager must stay the controlling rider");
                })
                .thenSucceed();
    }

    private static void compositeCamelCaravan(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        CamelHusk camel = helper.spawn(
                EntityType.CAMEL_HUSK,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        Husk husk = helper.spawn(
                EntityType.HUSK,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        Parched parched = helper.spawn(
                EntityType.PARCHED,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        husk.startRiding(camel, true, true);
        parched.startRiding(camel, true, true);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.isActiveCamel(camel),
                            "Camel husk caravan must be recognized as an active composite");
                    helper.assertTrue(camel.getPassengers().size() == 2, "Both caravan riders must stay mounted");
                })
                .thenSucceed();
    }

    private static void compositeNautilusTarget(GameTestHelper helper) {
        helper.setBlock(0, 0, 0, Blocks.STONE);
        helper.setBlock(2, 0, 0, Blocks.STONE);
        ZombieNautilus nautilus = helper.spawn(
                EntityType.ZOMBIE_NAUTILUS,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        Drowned drowned = helper.spawn(
                EntityType.DROWNED,
                0,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        Zombie target = helper.spawn(
                EntityType.ZOMBIE,
                2,
                1,
                0,
                net.minecraft.world.entity.EntitySpawnReason.NATURAL);
        drowned.startRiding(nautilus, true, true);
        drowned.setTarget(target);

        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    helper.assertTrue(
                            CompositeControl.isNautilusTargetMemory(
                                    nautilus.getBrain(),
                                    MemoryModuleType.ATTACK_TARGET),
                            "Nautilus Brain must expose the rider target as a read-only attack target");
                    helper.assertTrue(
                            CompositeControl.riderTargetForBrain(nautilus.getBrain()) == target,
                            "Nautilus charge target must come from the controlling drowned's existing target");
                    helper.assertTrue(
                            drowned.getTarget() == target,
                            "The composite must not rewrite the rider's target");
                })
                .thenSucceed();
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
