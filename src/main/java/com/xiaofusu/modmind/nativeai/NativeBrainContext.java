package com.xiaofusu.modmind.nativeai;

import com.xiaofusu.modmind.ai.context.TrialMemberContext;
import com.xiaofusu.modmind.ai.context.TrialSpawnerContextProvider;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.monster.warden.AngerLevel;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.block.entity.CreakingHeartBlockEntity;
import org.jspecify.annotations.Nullable;

/**
 * Read-only snapshot of vanilla state used by the native-Brain adapters. No
 * field here is written back into Brain memory.
 *
 * <p>The Breeze, Warden and Creaking sections are only populated for those
 * entity types; their booleans simply read whether the vanilla memory is
 * present at capture time. The trial-spawner section is populated from the
 * read-only provider for every entity; membership is never inferred from
 * position or timing.</p>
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
        boolean inLove,
        Pose pose,
        boolean breezeJumpTarget,
        boolean breezeJumpCooldown,
        boolean breezeJumpInhaling,
        boolean breezeLeavingWater,
        boolean breezeShoot,
        boolean breezeShootCharging,
        boolean breezeShootRecovering,
        boolean breezeShootCooldown,
        @Nullable AngerLevel wardenAngerLevel,
        boolean wardenAngryAtPresent,
        boolean wardenRoarTarget,
        boolean wardenNearestAttackable,
        boolean wardenVibrationCooldown,
        boolean wardenDisturbanceLocation,
        boolean wardenRecentProjectile,
        boolean wardenTouchCooldown,
        boolean wardenEmerging,
        boolean wardenDigCooldown,
        boolean wardenSonicBoomCooldown,
        boolean wardenSonicBoomSoundCooldown,
        boolean wardenSonicBoomSoundDelay,
        boolean creakingCanMove,
        boolean creakingActive,
        boolean creakingTearingDown,
        boolean creakingHeartBound,
        @Nullable BlockPos creakingHomePos,
        boolean creakingProtectedByHeart,
        boolean creakingAttackCoolingDown,
        boolean creakingNearestVisibleAttackablePlayers,
        @Nullable TrialMemberContext trialMember) {

    public static NativeBrainContext capture(Mob mob) {
        Brain<?> brain = mob.getBrain();
        Breeze breeze = mob instanceof Breeze breezeMob ? breezeMob : null;
        Warden warden = mob instanceof Warden wardenMob ? wardenMob : null;
        Creaking creaking = mob instanceof Creaking creakingMob ? creakingMob : null;
        TrialMemberContext trialMember = TrialSpawnerContextProvider.memberContextOf(mob);

        BlockPos creakingHome = creaking != null ? creaking.getHomePos() : null;
        boolean creakingProtected = false;
        if (creaking != null && creakingHome != null
                && creaking.level().getBlockEntity(creakingHome) instanceof CreakingHeartBlockEntity heart) {
            creakingProtected = heart.isProtector(creaking);
        }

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
                mob instanceof Animal animal && animal.isInLove(),
                mob.getPose(),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_JUMP_TARGET),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_JUMP_COOLDOWN),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_JUMP_INHALING),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_LEAVING_WATER),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_SHOOT),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_SHOOT_CHARGING),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_SHOOT_RECOVERING),
                breeze != null && brain.hasMemoryValue(MemoryModuleType.BREEZE_SHOOT_COOLDOWN),
                warden != null ? warden.getAngerLevel() : null,
                warden != null && warden.getEntityAngryAt().isPresent(),
                warden != null && brain.hasMemoryValue(MemoryModuleType.ROAR_TARGET),
                warden != null && brain.hasMemoryValue(MemoryModuleType.NEAREST_ATTACKABLE),
                warden != null && brain.hasMemoryValue(MemoryModuleType.VIBRATION_COOLDOWN),
                warden != null && brain.hasMemoryValue(MemoryModuleType.DISTURBANCE_LOCATION),
                warden != null && brain.hasMemoryValue(MemoryModuleType.RECENT_PROJECTILE),
                warden != null && brain.hasMemoryValue(MemoryModuleType.TOUCH_COOLDOWN),
                warden != null && brain.hasMemoryValue(MemoryModuleType.IS_EMERGING),
                warden != null && brain.hasMemoryValue(MemoryModuleType.DIG_COOLDOWN),
                warden != null && brain.hasMemoryValue(MemoryModuleType.SONIC_BOOM_COOLDOWN),
                warden != null && brain.hasMemoryValue(MemoryModuleType.SONIC_BOOM_SOUND_COOLDOWN),
                warden != null && brain.hasMemoryValue(MemoryModuleType.SONIC_BOOM_SOUND_DELAY),
                creaking != null && creaking.canMove(),
                creaking != null && creaking.isActive(),
                creaking != null && creaking.isTearingDown(),
                creaking != null && creaking.isHeartBound(),
                creakingHome,
                creakingProtected,
                creaking != null && brain.hasMemoryValue(MemoryModuleType.ATTACK_COOLING_DOWN),
                creaking != null && brain.hasMemoryValue(MemoryModuleType.NEAREST_VISIBLE_ATTACKABLE_PLAYERS),
                trialMember);
    }

    private static boolean isConverting(Mob mob) {
        if (mob instanceof AbstractPiglin piglin) {
            return piglin.isConverting();
        }

        return mob instanceof Hoglin hoglin && hoglin.isConverting();
    }
}
