package com.xiaofusu.modmind;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side tuning for the MobMind AI integration layer.
 *
 * <p>Defaults ship with the documented profiles enabled and bounded radii/caps.
 * The native-Brain movement overlay is enabled by default; each profile still
 * applies its own activity, ride, item and event gates.</p>
 */
public final class MobMindConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLE_TACTICAL_BRAINS = BUILDER
            .comment("Enable the GoalSelector TacticalBrain profiles selected below.")
            .define("enableTacticalBrains", true);
    public static final ModConfigSpec.BooleanValue ENABLE_ENDERMAN = BUILDER
            .comment("Enable the Enderman combat-approach profile.")
            .define("enableEnderman", true);
    public static final ModConfigSpec.BooleanValue ENABLE_BLAZE = BUILDER
            .comment("Enable the Blaze combat-approach and attack profile.")
            .define("enableBlaze", true);
    public static final ModConfigSpec.BooleanValue ENABLE_GHAST = BUILDER
            .comment("Enable the Ghast flight and look profile.")
            .define("enableGhast", true);
    public static final ModConfigSpec.BooleanValue ENABLE_ZOMBIE = BUILDER
            .comment("Enable the Zombie-family combat profile (zombie, husk, drowned, zombie villager, zombified piglin).")
            .define("enableZombie", true);
    public static final ModConfigSpec.BooleanValue ENABLE_SKELETON = BUILDER
            .comment("Enable the Skeleton-family combat profile (skeleton, stray, bogged, parched, wither skeleton).")
            .define("enableSkeleton", true);
    public static final ModConfigSpec.BooleanValue ENABLE_PILLAGER = BUILDER
            .comment("Enable the Pillager crossbow combat profile.")
            .define("enablePillager", true);
    public static final ModConfigSpec.BooleanValue ENABLE_VINDICATOR = BUILDER
            .comment("Enable the Vindicator melee and raid door profile.")
            .define("enableVindicator", true);
    public static final ModConfigSpec.BooleanValue ENABLE_EVOKER = BUILDER
            .comment("Enable the Evoker movement and casting profile.")
            .define("enableEvoker", true);
    public static final ModConfigSpec.BooleanValue ENABLE_ILLUSIONER = BUILDER
            .comment("Enable the Illusioner casting and bow profile.")
            .define("enableIllusioner", true);
    public static final ModConfigSpec.BooleanValue ENABLE_RAVAGER = BUILDER
            .comment("Enable the Ravager heavy melee profile.")
            .define("enableRavager", true);
    public static final ModConfigSpec.BooleanValue ENABLE_WITCH = BUILDER
            .comment("Enable the Witch throw, self-drink and healing-target profile.")
            .define("enableWitch", true);
    public static final ModConfigSpec.BooleanValue ENABLE_SPIDER = BUILDER
            .comment("Enable the Spider/Cave Spider melee, leap and Armadillo-avoidance profile (dark light only).")
            .define("enableSpider", true);
    public static final ModConfigSpec.BooleanValue ENABLE_GUARDIAN = BUILDER
            .comment("Enable the Guardian/Elder Guardian water beam profile.")
            .define("enableGuardian", true);
    public static final ModConfigSpec.BooleanValue ENABLE_CREEPER = BUILDER
            .comment("Enable the Creeper approach and swell-direction profile.")
            .define("enableCreeper", true);
    public static final ModConfigSpec.BooleanValue ENABLE_PHANTOM = BUILDER
            .comment("Enable the Phantom SWOOP movement and sweep profile.")
            .define("enablePhantom", true);
    public static final ModConfigSpec.BooleanValue ENABLE_COMPOSITE_MOBS = BUILDER
            .comment("Enable the independent control layer for vanilla rider/mount combinations.")
            .define("enableCompositeMobs", true);
    public static final ModConfigSpec.BooleanValue ENABLE_CHICKEN_JOCKEY = BUILDER
            .comment("Enable the Chicken Jockey movement-speed source fix.")
            .define("enableChickenJockey", true);
    public static final ModConfigSpec.BooleanValue ENABLE_SPIDER_JOCKEY = BUILDER
            .comment("Enable the Spider Jockey spider movement/attack and rider movement-absorption fix.")
            .define("enableSpiderJockey", true);
    public static final ModConfigSpec.BooleanValue ENABLE_RAVAGER_RIDER = BUILDER
            .comment("Enable the Ravager rider movement-absorption fix.")
            .define("enableRavagerRider", true);
    public static final ModConfigSpec.BooleanValue ENABLE_CAMEL_HUSK_CARAVAN = BUILDER
            .comment("Enable the Camel Husk caravan native-Brain suppression fix.")
            .define("enableCamelHuskCaravan", true);
    public static final ModConfigSpec.BooleanValue ENABLE_ZOMBIE_NAUTILUS_JOCKEY = BUILDER
            .comment("Enable the Zombie Nautilus jockey charge-target and movement-ownership fix.")
            .define("enableZombieNautilusJockey", true);
    public static final ModConfigSpec.BooleanValue ENABLE_RAID_ROLES = BUILDER
            .comment("Enable read-only raid combat roles (HOLD_RANGE/PRESSURE/FLANK) for eligible Brain-controlled raiders in a stable squad.")
            .define("enableRaidRoles", true);
    public static final ModConfigSpec.BooleanValue ENABLE_RAID_SQUAD = BUILDER
            .comment("Enable raid squad membership, shared village route traversal, support following and the no-target raid move goal.")
            .define("enableRaidSquad", true);
    public static final ModConfigSpec.BooleanValue ENABLE_RAID_BOIDS = BUILDER
            .comment("Enable bounded raid squad Boids (separation, cohesion, alignment, formation and flank bias).")
            .define("enableRaidBoids", true);
    public static final ModConfigSpec.BooleanValue ENABLE_SAFE_MOVEMENT = BUILDER
            .comment("Enable safe ground movement: returnable paths for ordinary movement, edge-first target entry, and safe prefixes.")
            .define("enableSafeMovement", true);
    public static final ModConfigSpec.BooleanValue ENABLE_LAYERED_PATHFINDING = BUILDER
            .comment("Opt in to the Layered/async ground path backend. Native remains the default and fallback.")
            .define("enableLayeredPathfinding", false);
    public static final ModConfigSpec.ConfigValue<String> LAYERED_PATHFINDING_TYPES = BUILDER
            .comment("Comma-separated entity IDs allowed to use Layered pathfinding, e.g. minecraft:zombie,minecraft:skeleton. Empty allows every profile that opts in.")
            .define("layeredPathfindingTypes", "");
    public static final ModConfigSpec.IntValue LAYERED_MAX_VISITED_NODES = BUILDER
            .comment("Maximum A* nodes visited per Layered request. Exhaustion is reported as NODE_BUDGET_EXHAUSTED, not UNREACHABLE.")
            .defineInRange("layeredMaxVisitedNodes", 8192, 256, 32768);
    public static final ModConfigSpec.IntValue LAYERED_WORKER_THREADS = BUILDER
            .comment("Bounded worker threads for Layered path computation.")
            .defineInRange("layeredWorkerThreads", 2, 1, 4);
    public static final ModConfigSpec.IntValue LAYERED_MAX_IN_FLIGHT_PER_LEVEL = BUILDER
            .comment("Maximum Layered requests in flight per server level.")
            .defineInRange("layeredMaxInFlightPerLevel", 8, 1, 32);
    public static final ModConfigSpec.IntValue LAYERED_MAX_DISPATCH_PER_TICK = BUILDER
            .comment("Maximum Layered requests snapshotted and dispatched per level tick.")
            .defineInRange("layeredMaxDispatchPerTick", 2, 1, 16);
    public static final ModConfigSpec.IntValue LAYERED_MAX_COMMIT_PER_TICK = BUILDER
            .comment("Maximum completed Layered results validated and committed per level tick.")
            .defineInRange("layeredMaxCommitPerTick", 2, 1, 16);
    public static final ModConfigSpec.IntValue LAYERED_MAX_SNAPSHOT_SECTIONS = BUILDER
            .comment("Maximum immutable chunk sections retained by the shared snapshot cache.")
            .defineInRange("layeredMaxSnapshotSections", 512, 64, 4096);
    public static final ModConfigSpec.IntValue LAYERED_MAX_SECTIONS_PER_REQUEST = BUILDER
            .comment("Maximum chunk sections captured for one Layered request; larger requests fall back to Native.")
            .defineInRange("layeredMaxSectionsPerRequest", 256, 32, 1024);
    public static final ModConfigSpec.IntValue LAYERED_VERTICAL_RADIUS = BUILDER
            .comment("Maximum vertical snapshot radius around the start position for Layered requests.")
            .defineInRange("layeredVerticalRadius", 24, 8, 64);
    public static final ModConfigSpec.IntValue LAYERED_RESULT_CACHE_SIZE = BUILDER
            .comment("Maximum completed Layered results retained by the failure/success cache.")
            .defineInRange("layeredResultCacheSize", 128, 16, 1024);
    public static final ModConfigSpec.IntValue LAYERED_MAX_COMPUTE_MILLIS = BUILDER
            .comment("Soft per-request compute deadline in the worker; exceeding it reports NODE_BUDGET_EXHAUSTED.")
            .defineInRange("layeredMaxComputeMillis", 20, 1, 100);
    public static final ModConfigSpec.IntValue ACTIVATION_RADIUS = BUILDER
            .comment("Activation radius in blocks (degraded detail layer boundary). Release adds a 25% hysteresis margin.")
            .defineInRange("activationRadius", 32, 8, 128);
    public static final ModConfigSpec.IntValue FULL_DETAIL_RADIUS = BUILDER
            .comment("Full detail layer radius in blocks. Boids and zombie leader following only run inside this radius.")
            .defineInRange("fullDetailRadius", 16, 4, 64);
    public static final ModConfigSpec.IntValue MAX_ACTIVE_AGENTS_PER_LEVEL = BUILDER
            .comment("Maximum active TacticalBrain agents in one level.")
            .defineInRange("maxActiveAgentsPerLevel", 64, 1, 512);
    public static final ModConfigSpec.BooleanValue ENABLE_ZOMBIE_BOIDS = BUILDER
            .comment("Enable bounded separation for active adult zombie, husk and zombie villager agents in the full detail layer.")
            .define("enableZombieBoids", true);
    public static final ModConfigSpec.IntValue BOIDS_MAX_NEIGHBORS = BUILDER
            .comment("Maximum same-profile active neighbors inspected by zombie Boids.")
            .defineInRange("boidsMaxNeighbors", 6, 1, 16);
    public static final ModConfigSpec.DoubleValue BOIDS_STRENGTH = BUILDER
            .comment("Maximum horizontal separation added to velocity per tick by zombie Boids.")
            .defineInRange("boidsStrength", 0.02D, 0.0D, 0.1D);
    public static final ModConfigSpec.BooleanValue ENABLE_ZOMBIE_LEADER_FOLLOW = BUILDER
            .comment("Enable bounded movement anchoring toward an existing vanilla zombie leader in the full detail layer.")
            .define("enableZombieLeaderFollow", true);
    public static final ModConfigSpec.DoubleValue ZOMBIE_LEADER_FOLLOW_STRENGTH = BUILDER
            .comment("Maximum horizontal pull toward the existing zombie leader per tick.")
            .defineInRange("zombieLeaderFollowStrength", 0.02D, 0.0D, 0.1D);

    public static final ModConfigSpec.BooleanValue ENABLE_NATIVE_READ_ONLY_CONTEXT = BUILDER
            .comment("Maintain read-only native-Brain context for Piglin, Piglin Brute, Hoglin, Zoglin, Breeze, Warden and Creaking.")
            .define("enableNativeReadOnlyContext", true);
    public static final ModConfigSpec.BooleanValue ENABLE_BREEZE = BUILDER
            .comment("Enable the Breeze native-Brain read-only context.")
            .define("enableBreeze", true);
    public static final ModConfigSpec.BooleanValue ENABLE_WARDEN = BUILDER
            .comment("Enable the Warden native-Brain read-only context.")
            .define("enableWarden", true);
    public static final ModConfigSpec.BooleanValue ENABLE_CREAKING = BUILDER
            .comment("Enable the Creaking native-Brain read-only context.")
            .define("enableCreaking", true);
    public static final ModConfigSpec.BooleanValue ENABLE_NATIVE_MOVEMENT_OVERLAY = BUILDER
            .comment("Enable the bounded native-Brain movement overlay. Per-profile activity, ride, item and event gates still apply.")
            .define("enableNativeMovementOverlay", true);
    public static final ModConfigSpec.IntValue NATIVE_OVERLAY_MAX_NEIGHBORS = BUILDER
            .comment("Maximum nearby same-type neighbors inspected by the native-Brain movement overlay.")
            .defineInRange("nativeOverlayMaxNeighbors", 4, 1, 16);
    public static final ModConfigSpec.DoubleValue NATIVE_OVERLAY_STRENGTH = BUILDER
            .comment("Maximum horizontal separation added to velocity per tick by the native-Brain overlay.")
            .defineInRange("nativeOverlayStrength", 0.02D, 0.0D, 0.1D);

    public static final ModConfigSpec.BooleanValue ENABLE_WITHER_BOSS_AI = BUILDER
            .comment("Enable the D-31 WitherBoss vanilla-component choreography (side-head spread, three-head focus window, hurt reaction and obstruction approach).")
            .define("enableWitherBossAI", true);
    public static final ModConfigSpec.BooleanValue ENABLE_ENDER_DRAGON_BOSS_AI = BUILDER
            .comment("Enable the D-30 EnderDragon vanilla-component choreography (multi-shot strafe window, overflight breath, fireball-to-charge and sweep).")
            .define("enableEnderDragonBossAI", true);
    static final ModConfigSpec SPEC = BUILDER.build();

    private MobMindConfig() {
    }
}
