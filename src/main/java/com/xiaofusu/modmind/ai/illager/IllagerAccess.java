package com.xiaofusu.modmind.ai.illager;

import java.util.Set;

import com.xiaofusu.modmind.ai.context.PatrolContextProvider;
import com.xiaofusu.modmind.ai.context.PatrolEventContext;
import com.xiaofusu.modmind.ai.context.RaidContextProvider;
import com.xiaofusu.modmind.ai.context.RaidEventContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.monster.PatrollingMonster;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.Illusioner;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import org.jspecify.annotations.Nullable;

/**
 * Narrow read-only access used by the illager profiles. The access transformer
 * exposes vanilla state that has no public getter; this class keeps the reads
 * in one place and never writes gameplay state.
 */
public final class IllagerAccess {
    private static final Set<String> VANILLA_RAID_MOVE_GOALS = Set.of(
            "net.minecraft.world.entity.ai.goal.PathfindToRaidGoal",
            "net.minecraft.world.entity.raid.Raider$ObtainRaidLeaderBannerGoal",
            "net.minecraft.world.entity.raid.Raider$RaiderCelebration",
            "net.minecraft.world.entity.raid.Raider$RaiderMoveThroughVillageGoal",
            "net.minecraft.world.entity.monster.PatrollingMonster$LongDistancePatrolGoal");

    private IllagerAccess() {
    }

    public static boolean isPatrolling(PatrollingMonster monster) {
        return monster.isPatrolling();
    }

    /**
     * Patrol context for Brain activation. Per the raid plan, an active raid
     * takes precedence over a stale patrol flag: vanilla setPatrolLeader also
     * sets patrolling=true for raid wave leaders, and a patrol member that
     * joined a raid is handled as a raid member. Non-raid patrols remain
     * entirely vanilla.
     */
    public static boolean isInPatrolContext(PatrollingMonster monster) {
        PatrolEventContext context = PatrolContextProvider.contextOf(monster);
        return context != null && !context.activeRaid();
    }

    public static boolean isJohnny(Vindicator vindicator) {
        return vindicator.isJohnny;
    }

    public static int spellCastingTicks(SpellcasterIllager mob) {
        return mob.spellCastingTickCount;
    }

    public static SpellcasterIllager.IllagerSpell currentSpell(SpellcasterIllager mob) {
        return mob.getCurrentSpell();
    }

    public static @Nullable Sheep wololoTarget(Evoker evoker) {
        return evoker.getWololoTarget();
    }

    public static boolean hasGroundNavigation(Mob mob) {
        return mob.getNavigation() instanceof GroundPathNavigation;
    }

    public static boolean hasUsableCrossbow(Pillager pillager) {
        ItemStack stack = pillager.getMainHandItem();
        return stack.getItem() instanceof CrossbowItem
                && stack.is(net.neoforged.neoforge.common.Tags.Items.PILLAGER_USABLE_CROSSBOWS);
    }

    public static boolean hasAllowedVindicatorWeapon(Vindicator vindicator) {
        ItemStack stack = vindicator.getMainHandItem();
        return stack.isEmpty() || stack.getItem() instanceof AxeItem;
    }

    public static boolean hasBowInEitherHand(Illusioner illusioner) {
        return illusioner.isHolding(stack -> stack.getItem() instanceof BowItem);
    }

    /**
     * Ravager.isImmobile() is protected. The public tick counters cover its
     * attack animation, stun and roar states; the base LivingEntity condition
     * is only death, which the common activation gate already excludes.
     */
    public static boolean isRavagerImmobile(Ravager ravager) {
        return ravager.getAttackTick() > 0
                || ravager.getStunnedTick() > 0
                || ravager.getRoarTick() > 0;
    }

    /**
     * True while one of the vanilla raid/patrol movement goals is still
     * running. Those goals own the route with the MOVE flag; the Brain must
     * release until they have stopped.
     */
    public static boolean isVanillaRaidMoveGoalRunning(Raider raider) {
        for (WrappedGoal wrapped : raider.goalSelector.getAvailableGoals()) {
            if (wrapped.isRunning() && VANILLA_RAID_MOVE_GOALS.contains(wrapped.getGoal().getClass().getName())) {
                return true;
            }
        }

        return false;
    }

    /**
     * Mirrors the door context used by vanilla {@code DoorInteractGoal.canUse}.
     * The open and break goals both require an active raid and a wooden door
     * (DoorBlock#isWoodenDoor also accepts copper doors because they can be
     * opened by hand) while the mob is colliding with that door and its
     * current path reaches it. The Brain releases in this context so the two
     * vanilla goals keep their original race.
     */
    public static boolean isInRaidDoorContext(Mob mob) {
        if (!(mob instanceof Raider raider)
                || !raider.hasActiveRaid()
                || !mob.horizontalCollision) {
            return false;
        }

        Path path = mob.getNavigation().getPath();
        if (path == null || path.isDone()) {
            return false;
        }

        for (int index = 0; index < Math.min(path.getNextNodeIndex() + 2, path.getNodeCount()); index++) {
            Node node = path.getNode(index);
            BlockPos doorPos = new BlockPos(node.x, node.y + 1, node.z);
            if (mob.distanceToSqr(doorPos.getX(), mob.getY(), doorPos.getZ()) <= 2.25D
                    && DoorBlock.isWoodenDoor(mob.level(), doorPos)) {
                return true;
            }
        }

        BlockPos above = mob.blockPosition().above();
        return DoorBlock.isWoodenDoor(mob.level(), above);
    }

    /**
     * The current raid (if any) must be active and have a live leader for the
     * raider's wave. A raider outside a raid is an individual combatant.
     */
    public static boolean hasUsableRaidContext(Raider raider) {
        RaidEventContext context = RaidContextProvider.contextOf(raider);
        if (context == null) {
            return true;
        }

        return context.active() && !context.over() && context.leaderAlive();
    }
}
