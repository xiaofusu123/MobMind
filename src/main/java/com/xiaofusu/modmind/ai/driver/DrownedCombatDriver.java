package com.xiaofusu.modmind.ai.driver;

import com.xiaofusu.modmind.ai.MechanicsDriver;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates Drowned's vanilla goal priorities while the Brain owns MOVE/LOOK:
 * daytime DrownedGoToWaterGoal (priority 1) preempts the trident or melee
 * attack (priority 2). DrownedGoToBeachGoal and DrownedSwimUpGoal keep their
 * original trigger/priority semantics: beach is blocked by the active attack
 * goal, while swim-up has no flags and continues to run on its own.
 */
public final class DrownedCombatDriver implements MechanicsDriver {
    private enum Mode {
        NONE,
        ATTACK,
        WATER
    }

    private final Drowned drowned;
    private final DrownedTridentDriver trident;
    private final MeleeAttackDriver melee;
    private @Nullable MechanicsDriver current;
    private Mode mode = Mode.NONE;

    public DrownedCombatDriver(Drowned drowned) {
        this.drowned = drowned;
        this.trident = new DrownedTridentDriver(drowned);
        this.melee = new MeleeAttackDriver(
                (PathfinderMob) drowned,
                1.0D,
                false,
                MeleeAttackDriver.AggressiveStyle.ZOMBIE_ARM);
    }

    @Override
    public void start() {
        this.current = null;
        this.mode = Mode.NONE;
    }

    @Override
    public void stop() {
        if (this.current != null) {
            this.current.stop();
            this.current = null;
        }

        this.mode = Mode.NONE;
    }

    @Override
    public void tick() {
        boolean fullTick = AiTickClock.isFullAiTick(this.drowned);
        if (!fullTick) {
            // Only goals with requiresUpdateEveryTick tick on a half AI tick.
            if (this.mode == Mode.ATTACK && this.current != null) {
                this.current.tick();
            }
            return;
        }

        if (this.mode == Mode.WATER) {
            if (!this.drowned.getNavigation().isDone()) {
                return;
            }

            this.mode = Mode.NONE;
        }

        if (this.mode == Mode.NONE) {
            Vec3 waterPos = this.findWaterPos();
            if (waterPos != null) {
                this.startGoingToWater(waterPos);
                return;
            }

            this.current = this.selectAttackDriver();
            this.current.start();
            this.mode = Mode.ATTACK;
            this.current.tick();
            return;
        }

        // Mode.ATTACK on a full tick.
        Vec3 waterPos = this.findWaterPos();
        if (waterPos != null) {
            if (this.current != null) {
                this.current.stop();
                this.current = null;
            }

            this.startGoingToWater(waterPos);
            return;
        }

        MechanicsDriver desired = this.selectAttackDriver();
        if (desired != this.current) {
            if (this.current != null) {
                this.current.stop();
            }

            this.current = desired;
            this.current.start();
        }

        if (this.current != null) {
            this.current.tick();
        }
    }

    private MechanicsDriver selectAttackDriver() {
        return this.drowned.getMainHandItem().is(Items.TRIDENT) ? this.trident : this.melee;
    }

    private void startGoingToWater(Vec3 waterPos) {
        this.mode = Mode.WATER;
        this.drowned.getNavigation().moveTo(waterPos.x, waterPos.y, waterPos.z, 1.0D);
    }

    /**
     * Mirrors Drowned.DrownedGoToWaterGoal.canUse/getWaterPos.
     */
    private @Nullable Vec3 findWaterPos() {
        if (!this.drowned.level().isBrightOutside() || this.drowned.isInWater()) {
            return null;
        }

        RandomSource random = this.drowned.getRandom();
        BlockPos origin = this.drowned.blockPosition();
        for (int attempt = 0; attempt < 10; attempt++) {
            BlockPos candidate = origin.offset(
                    random.nextInt(20) - 10,
                    2 - random.nextInt(8),
                    random.nextInt(20) - 10);
            if (this.drowned.level().getBlockState(candidate).is(Blocks.WATER)) {
                return Vec3.atBottomCenterOf(candidate);
            }
        }

        return null;
    }
}
