package com.xiaofusu.modmind.ai.path;

import java.util.Arrays;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.level.material.Fluids;
import org.jspecify.annotations.Nullable;

/**
 * Main-thread capture of every entity property the worker-side evaluator
 * needs. No Mob is reachable from this record.
 */
public final class PathCapabilities {
    private final double width;
    private final double height;
    private final int entityWidth;
    private final int entityHeight;
    private final int entityDepth;
    private final double maxJumpHeight;
    private final double maxStep;
    private final int maxFallDistance;
    private final float followRange;
    private final boolean canFloat;
    private final boolean canPassDoors;
    private final boolean canOpenDoors;
    private final boolean canWalkOverFences;
    private final boolean canStandOnWater;
    private final boolean canStandOnLava;
    private final boolean avoidSun;
    private final boolean canPathToTargetsBelowSurface;
    private final boolean onGround;
    private final boolean inWater;
    private final float[] malus;
    private final long signature;

    private PathCapabilities(
            double width,
            double height,
            int entityWidth,
            int entityHeight,
            int entityDepth,
            double maxJumpHeight,
            double maxStep,
            int maxFallDistance,
            float followRange,
            boolean canFloat,
            boolean canPassDoors,
            boolean canOpenDoors,
            boolean canWalkOverFences,
            boolean canStandOnWater,
            boolean canStandOnLava,
            boolean avoidSun,
            boolean canPathToTargetsBelowSurface,
            boolean onGround,
            boolean inWater,
            float[] malus) {
        this.width = width;
        this.height = height;
        this.entityWidth = entityWidth;
        this.entityHeight = entityHeight;
        this.entityDepth = entityDepth;
        this.maxJumpHeight = maxJumpHeight;
        this.maxStep = maxStep;
        this.maxFallDistance = maxFallDistance;
        this.followRange = followRange;
        this.canFloat = canFloat;
        this.canPassDoors = canPassDoors;
        this.canOpenDoors = canOpenDoors;
        this.canWalkOverFences = canWalkOverFences;
        this.canStandOnWater = canStandOnWater;
        this.canStandOnLava = canStandOnLava;
        this.avoidSun = avoidSun;
        this.canPathToTargetsBelowSurface = canPathToTargetsBelowSurface;
        this.onGround = onGround;
        this.inWater = inWater;
        this.malus = malus.clone();
        long hash = 17L;
        hash = 31L * hash + Double.hashCode(width);
        hash = 31L * hash + Double.hashCode(height);
        hash = 31L * hash + Double.hashCode(maxJumpHeight);
        hash = 31L * hash + Double.hashCode(maxStep);
        hash = 31L * hash + maxFallDistance;
        hash = 31L * hash + Float.floatToIntBits(followRange);
        hash = 31L * hash + (canFloat ? 1 : 0);
        hash = 31L * hash + (canPassDoors ? 1 : 0);
        hash = 31L * hash + (canOpenDoors ? 1 : 0);
        hash = 31L * hash + (canWalkOverFences ? 1 : 0);
        hash = 31L * hash + (canStandOnWater ? 1 : 0);
        hash = 31L * hash + (canStandOnLava ? 1 : 0);
        hash = 31L * hash + (avoidSun ? 1 : 0);
        hash = 31L * hash + (canPathToTargetsBelowSurface ? 1 : 0);
        hash = 31L * hash + (onGround ? 1 : 0);
        hash = 31L * hash + (inWater ? 1 : 0);
        hash = 31L * hash + Arrays.hashCode(this.malus);
        this.signature = hash;
    }

    public static @Nullable PathCapabilities capture(Mob mob) {
        if (!(mob.getNavigation() instanceof GroundPathNavigation navigation)
                || navigation.getNodeEvaluator().getClass() != WalkNodeEvaluator.class) {
            return null;
        }

        WalkNodeEvaluator evaluator = (WalkNodeEvaluator)navigation.getNodeEvaluator();
        double width = mob.getBbWidth();
        double height = mob.getBbHeight();
        int entityWidth = (int)Math.floor(width + 1.0F);
        int entityHeight = (int)Math.floor(height + 1.0F);
        double maxStep = mob.maxUpStep();
        double maxJumpHeight = Math.max(1.125D, maxStep);
        PathType[] types = PathType.values();
        float[] malus = new float[types.length];
        for (PathType type : types) {
            malus[type.ordinal()] = mob.getPathfindingMalus(type);
        }

        return new PathCapabilities(
                width,
                height,
                entityWidth,
                entityHeight,
                entityWidth,
                maxJumpHeight,
                maxStep,
                mob.getMaxFallDistance(),
                (float)mob.getAttributeValue(Attributes.FOLLOW_RANGE),
                evaluator.canFloat(),
                evaluator.canPassDoors(),
                evaluator.canOpenDoors(),
                evaluator.canWalkOverFences(),
                mob.canStandOnFluid(Fluids.WATER.defaultFluidState()),
                mob.canStandOnFluid(Fluids.LAVA.defaultFluidState()),
                navigation.avoidSun,
                navigation.canPathToTargetsBelowSurface,
                mob.onGround(),
                mob.isInWater(),
                malus);
    }

    public double width() {
        return this.width;
    }

    public double height() {
        return this.height;
    }

    public int entityWidth() {
        return this.entityWidth;
    }

    public int entityHeight() {
        return this.entityHeight;
    }

    public int entityDepth() {
        return this.entityDepth;
    }

    public double maxJumpHeight() {
        return this.maxJumpHeight;
    }

    public double maxStep() {
        return this.maxStep;
    }

    public int maxFallDistance() {
        return this.maxFallDistance;
    }

    public float followRange() {
        return this.followRange;
    }

    public boolean canFloat() {
        return this.canFloat;
    }

    public boolean canPassDoors() {
        return this.canPassDoors;
    }

    public boolean canOpenDoors() {
        return this.canOpenDoors;
    }

    public boolean canWalkOverFences() {
        return this.canWalkOverFences;
    }

    public boolean canStandOnWater() {
        return this.canStandOnWater;
    }

    public boolean canStandOnLava() {
        return this.canStandOnLava;
    }

    public boolean avoidSun() {
        return this.avoidSun;
    }

    public boolean canPathToTargetsBelowSurface() {
        return this.canPathToTargetsBelowSurface;
    }

    public boolean onGround() {
        return this.onGround;
    }

    public boolean inWater() {
        return this.inWater;
    }

    public float malus(PathType type) {
        return this.malus[type.ordinal()];
    }

    public long signature() {
        return this.signature;
    }
}
