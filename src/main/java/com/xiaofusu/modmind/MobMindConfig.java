package com.xiaofusu.modmind;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Server-side tuning for the MobMind AI integration layer.
 *
 * <p>Defaults are deliberately conservative. The native-Brain movement overlay is
 * opt-in until its per-profile vanilla comparison has been completed.</p>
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
    public static final ModConfigSpec.IntValue ACTIVATION_RADIUS = BUILDER
            .comment("Activation radius in blocks. Release adds a 25% hysteresis margin.")
            .defineInRange("activationRadius", 32, 8, 128);
    public static final ModConfigSpec.IntValue MAX_ACTIVE_AGENTS_PER_LEVEL = BUILDER
            .comment("Maximum active TacticalBrain agents in one level.")
            .defineInRange("maxActiveAgentsPerLevel", 64, 1, 512);

    public static final ModConfigSpec.BooleanValue ENABLE_NATIVE_READ_ONLY_CONTEXT = BUILDER
            .comment("Maintain read-only native-Brain context for Piglin, Piglin Brute, Hoglin and Zoglin.")
            .define("enableNativeReadOnlyContext", true);
    public static final ModConfigSpec.BooleanValue ENABLE_NATIVE_MOVEMENT_OVERLAY = BUILDER
            .comment("Allow the bounded native-Brain movement overlay. Off by default until per-profile vanilla comparison passes.")
            .define("enableNativeMovementOverlay", false);
    public static final ModConfigSpec.IntValue NATIVE_OVERLAY_MAX_NEIGHBORS = BUILDER
            .comment("Maximum nearby same-type neighbors inspected by the native-Brain movement overlay.")
            .defineInRange("nativeOverlayMaxNeighbors", 4, 1, 16);
    public static final ModConfigSpec.DoubleValue NATIVE_OVERLAY_STRENGTH = BUILDER
            .comment("Maximum horizontal separation added to velocity per tick by the native-Brain overlay.")
            .defineInRange("nativeOverlayStrength", 0.02D, 0.0D, 0.1D);

    static final ModConfigSpec SPEC = BUILDER.build();

    private MobMindConfig() {
    }
}
