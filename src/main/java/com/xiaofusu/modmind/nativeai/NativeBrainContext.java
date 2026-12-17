package com.xiaofusu.modmind.nativeai;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.schedule.Activity;
import org.jspecify.annotations.Nullable;

/**
 * Read-only snapshot of vanilla state used by the native-Brain adapters. No
 * field here is written back into Brain memory.
 */
public record NativeBrainContext(
        @Nullable LivingEntity target,
        @Nullable Activity activity,
        boolean baby,
        boolean converting,
        boolean leashed,
        boolean passenger,
        boolean vehicle,
        boolean usingItem,
        boolean admiringItem,
        boolean admiringDisabled,
        boolean huntedRecently,
        boolean rideTarget,
        boolean angryAt,
        boolean universalAnger,
        boolean avoidTarget,
        boolean hurtBy,
        boolean breedTarget,
        boolean pacified,
        boolean nearestRepellent,
        boolean nearestHuntableHoglin,
        boolean nearestAdultPiglin,
        boolean nearestBabyHoglin,
        boolean inLove) {

    public static NativeBrainContext capture(Mob mob) {
        Brain<?> brain = mob.getBrain();
        return new NativeBrainContext(
                mob.getTarget(),
                brain.getActiveNonCoreActivity().orElse(null),
                mob.isBaby(),
                isConverting(mob),
                mob.isLeashed(),
                mob.isPassenger(),
                mob.isVehicle(),
                mob.isUsingItem(),
                brain.hasMemoryValue(MemoryModuleType.ADMIRING_ITEM),
                brain.hasMemoryValue(MemoryModuleType.ADMIRING_DISABLED),
                brain.hasMemoryValue(MemoryModuleType.HUNTED_RECENTLY),
                brain.hasMemoryValue(MemoryModuleType.RIDE_TARGET),
                brain.hasMemoryValue(MemoryModuleType.ANGRY_AT),
                brain.hasMemoryValue(MemoryModuleType.UNIVERSAL_ANGER),
                brain.hasMemoryValue(MemoryModuleType.AVOID_TARGET),
                brain.hasMemoryValue(MemoryModuleType.HURT_BY),
                brain.hasMemoryValue(MemoryModuleType.BREED_TARGET),
                brain.hasMemoryValue(MemoryModuleType.PACIFIED),
                brain.hasMemoryValue(MemoryModuleType.NEAREST_REPELLENT),
                brain.hasMemoryValue(MemoryModuleType.NEAREST_VISIBLE_HUNTABLE_HOGLIN),
                brain.hasMemoryValue(MemoryModuleType.NEAREST_VISIBLE_ADULT_PIGLIN),
                brain.hasMemoryValue(MemoryModuleType.NEAREST_VISIBLE_BABY_HOGLIN),
                mob instanceof Animal animal && animal.isInLove());
    }

    private static boolean isConverting(Mob mob) {
        if (mob instanceof AbstractPiglin piglin) {
            return piglin.isConverting();
        }

        return mob instanceof Hoglin hoglin && hoglin.isConverting();
    }
}
