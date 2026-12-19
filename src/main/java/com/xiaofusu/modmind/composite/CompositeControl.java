package com.xiaofusu.modmind.composite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.xiaofusu.modmind.MobMind;
import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.ChargeAttack;
import net.minecraft.world.entity.ai.behavior.CountDownCooldownTicks;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.camel.CamelHusk;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.nautilus.ZombieNautilus;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.illager.Evoker;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.illager.Vindicator;
import net.minecraft.world.entity.monster.skeleton.Parched;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Husk;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import org.jspecify.annotations.Nullable;

/**
 * Server-side control layer for the vanilla rider/mount combinations that have
 * confirmed AI defects. It does not create a Brain or drive attacks. It only
 * records which member currently owns movement, absorbs the other member's
 * movement output, and exposes narrow read-only state to the vanilla Brain for
 * the Zombie Nautilus charge.
 *
 * <p>Every state is derived from live vanilla relationships and is discarded
 * when those relationships end. No NBT, cross-dimension state or client
 * synchronization is used.</p>
 */
public final class CompositeControl {
    private static final Map<ServerLevel, LevelState> LEVELS = new IdentityHashMap<>();
    private static final Map<Mob, ActiveComposite> ACTIVE = new IdentityHashMap<>();
    private static final Set<Mob> ABSORBED_RIDERS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Map<Brain<?>, Mob> NAUTILUS_BRAINS = new IdentityHashMap<>();

    private CompositeControl() {
    }

    public static void onMobJoin(ServerLevel level, Mob mob) {
        if (!isCompositeMountType(mob.getType()) || !mob.isVehicle()) {
            return;
        }

        levelState(level).candidates.add(mob);
    }

    public static void onMount(ServerLevel level, Mob mob) {
        if (isCompositeMountType(mob.getType())) {
            levelState(level).candidates.add(mob);
        }
    }

    public static void onMobLeave(ServerLevel level, Mob mob) {
        LevelState state = LEVELS.get(level);
        if (state == null) {
            return;
        }

        state.candidates.remove(mob);
        ActiveComposite own = ACTIVE.get(mob);
        if (own != null) {
            release(level, own);
            return;
        }

        // A rider is not a candidate mount, but its departure must release the
        // mount state immediately rather than waiting for the next mount tick.
        List<ActiveComposite> affected = new ArrayList<>();
        for (Mob mount : state.active) {
            ActiveComposite active = ACTIVE.get(mount);
            if (active != null && (active.controller == mob || active.absorbed.contains(mob))) {
                affected.add(active);
            }
        }
        for (ActiveComposite active : affected) {
            release(level, active);
        }
    }

    public static void onLevelUnload(ServerLevel level) {
        LevelState state = LEVELS.remove(level);
        if (state == null) {
            return;
        }

        for (Mob mount : new ArrayList<>(state.active)) {
            ActiveComposite active = ACTIVE.get(mount);
            if (active != null) {
                release(level, active);
            }
        }
        state.candidates.clear();
        state.active.clear();
    }

    public static void onLevelTick(ServerLevel level) {
        LevelState state = LEVELS.computeIfAbsent(level, ignored -> new LevelState());
        if (!MobMindConfig.ENABLE_COMPOSITE_MOBS.getAsBoolean()) {
            releaseAll(level, state);
            return;
        }

        for (Mob mount : new ArrayList<>(state.active)) {
            ActiveComposite active = ACTIVE.get(mount);
            if (active == null) {
                state.active.remove(mount);
                continue;
            }

            try {
                if (!isUsableMount(level, mount)) {
                    release(level, active);
                    continue;
                }

                Kind kind = classify(mount);
                if (kind == null || kind != active.kind) {
                    release(level, active);
                    continue;
                }

                reconcile(active);
                if (kind == Kind.SPIDER_JOCKEY && mount instanceof Spider spider) {
                    enableSpiderFlags(spider);
                }
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind composite reconcile failed for {} ({}); reverting to vanilla",
                        mount.getType(),
                        mount.getId(),
                        exception);
                release(level, active);
            }
        }

        for (Mob mount : new ArrayList<>(state.candidates)) {
            if (mount.isRemoved() || mount.level() != level) {
                state.candidates.remove(mount);
                continue;
            }

            if (ACTIVE.containsKey(mount)
                    || !isUsableMount(level, mount)
                    || !mount.isVehicle()
                    || !isFullAiTick(mount)) {
                continue;
            }

            Kind kind = classify(mount);
            if (kind == null) {
                continue;
            }

            try {
                activate(state, mount, kind);
            } catch (RuntimeException exception) {
                MobMind.LOGGER.error(
                        "MobMind composite activation failed for {} ({}); reverting to vanilla",
                        mount.getType(),
                        mount.getId(),
                        exception);
                ActiveComposite failed = ACTIVE.get(mount);
                if (failed != null) {
                    release(level, failed);
                }
            }
        }
    }

    /**
     * Used by the Mob.getNavigation()/getMoveControl() mixin. A rider whose
     * movement output is not owned by this combination keeps using its own
     * navigation and MoveControl, so vanilla attack Goals still run while their
     * movement requests never reach the mount.
     */
    public static boolean absorbsMovement(Mob mob) {
        return ABSORBED_RIDERS.contains(mob);
    }

    /**
     * TargetGoal.canReach() is a read-only target-selection probe, not a
     * movement output. An absorbed rider must keep probing from the mount, as
     * vanilla does, so target selection itself is unchanged.
     */
    public static PathNavigation targetReachNavigation(Mob rider) {
        if (ABSORBED_RIDERS.contains(rider)
                && rider.getControlledVehicle() instanceof Mob mount) {
            return mount.getNavigation();
        }
        return rider.getNavigation();
    }

    /**
     * Used by the LeapAtTargetGoal and SpiderAttackGoal narrow checks.
     */
    public static boolean isActiveSpider(Mob mob) {
        ActiveComposite active = ACTIVE.get(mob);
        return active != null && active.kind == Kind.SPIDER_JOCKEY;
    }

    /**
     * Used by the Camel.customServerAiStep guard while a Mob rider owns the
     * caravan's movement.
     */
    public static boolean isActiveCamel(Mob mob) {
        ActiveComposite active = ACTIVE.get(mob);
        return active != null && active.kind == Kind.CAMEL_HUSK_CARAVAN;
    }

    /**
     * Only the chicken jockey's effective movement speed source is changed.
     * The chicken and rider attribute values are left untouched.
     */
    public static double effectiveMovementSpeed(Mob mob, Holder<Attribute> attribute) {
        if (attribute == Attributes.MOVEMENT_SPEED) {
            ActiveComposite active = ACTIVE.get(mob);
            if (active != null
                    && active.kind == Kind.CHICKEN_JOCKEY
                    && active.controller != null
                    && active.controller.getVehicle() == mob
                    && active.controller.isAlive()) {
                return active.controller.getAttributeValue(Attributes.MOVEMENT_SPEED);
            }
        }

        return mob.getAttributeValue(attribute);
    }

    /**
     * Brain read-only substitution for the Zombie Nautilus charge. Only the
     * ATTACK_TARGET read view is redirected to the rider's existing target;
     * the actual memory is never written.
     */
    public static boolean isNautilusTargetMemory(Brain<?> brain, MemoryModuleType<?> type) {
        return type == MemoryModuleType.ATTACK_TARGET && NAUTILUS_BRAINS.containsKey(brain);
    }

    public static @Nullable LivingEntity riderTargetForBrain(Brain<?> brain) {
        Mob mount = NAUTILUS_BRAINS.get(brain);
        if (!(mount instanceof ZombieNautilus)) {
            return null;
        }

        ActiveComposite active = ACTIVE.get(mount);
        if (active == null || active.kind != Kind.ZOMBIE_NAUTILUS_JOCKEY) {
            return null;
        }

        Mob rider = controllingRider(mount);
        if (rider == null || rider != active.controller || !rider.isAlive() || rider.isRemoved()) {
            return null;
        }

        LivingEntity target = rider.getTarget();
        return isRiderTargetValid(rider, mount, target) ? target : null;
    }

    public static boolean suppressesNautilusBehavior(LivingEntity owner, BehaviorControl<?> behavior) {
        if (!(owner instanceof Mob mob) || !(mob instanceof ZombieNautilus)) {
            return false;
        }

        ActiveComposite active = ACTIVE.get(mob);
        if (active == null || active.kind != Kind.ZOMBIE_NAUTILUS_JOCKEY) {
            return false;
        }

        return !(behavior instanceof ChargeAttack) && !(behavior instanceof CountDownCooldownTicks);
    }

    /**
     * Called from ChargeAttack.start/stop mixins. During the vanilla charge the
     * nautilus temporarily becomes the movement owner; when the charge ends the
     * rider gets movement back without restoring any saved path.
     */
    public static void onChargeStart(Mob mount) {
        ActiveComposite active = ACTIVE.get(mount);
        if (active == null || active.kind != Kind.ZOMBIE_NAUTILUS_JOCKEY || !(mount instanceof ZombieNautilus)) {
            return;
        }

        updateMovementOwnership(active, true);
    }

    public static void onChargeStop(Mob mount) {
        ActiveComposite active = ACTIVE.get(mount);
        if (active == null || active.kind != Kind.ZOMBIE_NAUTILUS_JOCKEY) {
            return;
        }

        updateMovementOwnership(active, false);
    }

    /**
     * Vanilla {@code Ravager.updateControlFlags} keeps a raider-ridden
     * ravager's goals enabled, but its own RandomStrollGoal and
     * PathfindToRaidGoal still refuse to start when
     * {@code hasControllingPassenger()} is true. While this composite owns
     * movement the mount is the movement owner, so those goal checks must see
     * no controlling passenger. Riding, dismounting and control flags are not
     * changed by this query.
     */
    public static boolean hidesControllingPassengerForMount(Mob mount) {
        if (!(mount instanceof Ravager)) {
            return false;
        }

        ActiveComposite active = ACTIVE.get(mount);
        if (active == null || active.kind != Kind.RAVAGER_RIDER) {
            return false;
        }

        Mob controller = controllingRider(mount);
        return controller != null && controller.getType().is(EntityTypeTags.RAIDERS);
    }

    private static void activate(LevelState state, Mob mount, Kind kind) {
        Mob controller = controllingRider(mount);
        if (controller == null) {
            throw new IllegalStateException("Composite activation without a controlling Mob rider");
        }

        ActiveComposite active = new ActiveComposite(mount, kind);
        active.controller = controller;
        ACTIVE.put(mount, active);
        state.active.add(mount);

        boolean charging = false;
        if (kind == Kind.ZOMBIE_NAUTILUS_JOCKEY && mount instanceof ZombieNautilus nautilus) {
            NAUTILUS_BRAINS.put(nautilus.getBrain(), nautilus);
            stopNonChargeBehaviors(nautilus);
            charging = isChargeRunning(nautilus);
        } else if (kind == Kind.CAMEL_HUSK_CARAVAN && mount instanceof CamelHusk camel) {
            stopCamelBrain(camel);
        }

        updateMovementOwnership(active, charging);
        if (kind == Kind.SPIDER_JOCKEY && mount instanceof Spider spider) {
            enableSpiderFlags(spider);
        }
        MobMind.LOGGER.debug(
                "MobMind composite activated {} ({}) as {}",
                mount.getType(),
                mount.getId(),
                kind);
    }

    private static void reconcile(ActiveComposite active) {
        boolean charging = active.kind == Kind.ZOMBIE_NAUTILUS_JOCKEY
                && active.mount instanceof ZombieNautilus nautilus
                && isChargeRunning(nautilus);
        updateMovementOwnership(active, charging);
    }

    private static void updateMovementOwnership(ActiveComposite active, boolean charging) {
        Mob mount = active.mount;
        Mob controller = controllingRider(mount);
        if (controller == null) {
            return;
        }

        active.controller = controller;
        active.charging = charging;
        Mob nextOwner = movementOwner(active.kind, mount, controller, charging);
        if (nextOwner != active.movementOwner) {
            // Ownership changed: clear the previous owner's movement intent.
            clearMountMovement(mount);
            active.movementOwner = nextOwner;
        }

        for (Mob rider : new ArrayList<>(active.absorbed)) {
            boolean stillPresent = rider.getVehicle() == mount;
            boolean shouldAbsorb = stillPresent && shouldAbsorbPassenger(mount, rider, nextOwner);
            if (!shouldAbsorb) {
                stopOwnMovement(rider);
                active.absorbed.remove(rider);
                ABSORBED_RIDERS.remove(rider);
            }
        }

        for (Entity passenger : mount.getPassengers()) {
            if (!(passenger instanceof Mob rider) || !shouldAbsorbPassenger(mount, rider, nextOwner)) {
                continue;
            }

            if (active.absorbed.add(rider)) {
                ABSORBED_RIDERS.add(rider);
                // The rider was already using its own navigation, or has just
                // handed the shared navigation to the mount. In both cases its
                // own movement intent is cleared before it becomes absorbed.
                stopOwnMovement(rider);
            }
        }
    }

    private static boolean shouldAbsorbPassenger(Mob mount, Mob rider, Mob movementOwner) {
        return movementOwner == mount || rider != movementOwner;
    }

    private static @Nullable Mob movementOwner(Kind kind, Mob mount, Mob controller, boolean charging) {
        return switch (kind) {
            case SPIDER_JOCKEY, RAVAGER_RIDER -> mount;
            case ZOMBIE_NAUTILUS_JOCKEY -> charging ? mount : controller;
            case CHICKEN_JOCKEY, CAMEL_HUSK_CARAVAN -> controller;
        };
    }

    private static void release(ServerLevel level, ActiveComposite active) {
        Mob mount = active.mount;
        ACTIVE.remove(mount);
        LevelState state = LEVELS.get(level);
        if (state != null) {
            state.active.remove(mount);
        }

        if (active.kind == Kind.ZOMBIE_NAUTILUS_JOCKEY && mount instanceof ZombieNautilus nautilus) {
            NAUTILUS_BRAINS.remove(nautilus.getBrain());
        }

        // The absorbed riders must still resolve their own navigation while
        // their movement intent is being cleared.
        for (Mob rider : new ArrayList<>(active.absorbed)) {
            stopOwnMovement(rider);
            ABSORBED_RIDERS.remove(rider);
        }
        active.absorbed.clear();

        clearMountMovement(mount);
        if (active.kind == Kind.SPIDER_JOCKEY && mount instanceof Spider spider) {
            restoreSpiderFlags(spider);
        }
        MobMind.LOGGER.debug(
                "MobMind composite released {} ({}) as {}",
                mount.getType(),
                mount.getId(),
                active.kind);
    }

    private static void releaseAll(ServerLevel level, LevelState state) {
        for (Mob mount : new ArrayList<>(state.active)) {
            ActiveComposite active = ACTIVE.get(mount);
            if (active != null) {
                release(level, active);
            }
        }
    }

    private static void clearMountMovement(Mob mount) {
        mount.getNavigation().stop();
        mount.getMoveControl().setWait();
    }

    private static void stopOwnMovement(Mob rider) {
        rider.getNavigation().stop();
        rider.getMoveControl().setWait();
    }

    private static void enableSpiderFlags(Spider spider) {
        spider.goalSelector.enableControlFlag(Goal.Flag.MOVE);
        spider.goalSelector.enableControlFlag(Goal.Flag.LOOK);
        spider.goalSelector.enableControlFlag(Goal.Flag.JUMP);
    }

    /**
     * Re-applies Mob.updateControlFlags() for a spider that no longer has a
     * composite owner. Spider has no override, so this is the exact vanilla
     * rule for its MOVE/LOOK/JUMP flags.
     */
    private static void restoreSpiderFlags(Spider spider) {
        boolean canMoveOrLook = !(spider.getControllingPassenger() instanceof Mob);
        boolean canJump = canMoveOrLook && !(spider.getVehicle() instanceof AbstractBoat);
        spider.goalSelector.setControlFlag(Goal.Flag.MOVE, canMoveOrLook);
        spider.goalSelector.setControlFlag(Goal.Flag.LOOK, canMoveOrLook);
        spider.goalSelector.setControlFlag(Goal.Flag.JUMP, canJump);
    }

    @SuppressWarnings("unchecked")
    private static void stopCamelBrain(CamelHusk camel) {
        Brain<Camel> brain = (Brain<Camel>)camel.getBrain();
        ServerLevel level = (ServerLevel)camel.level();
        brain.stopAll(level, camel);
    }

    @SuppressWarnings("deprecation")
    private static void stopNonChargeBehaviors(ZombieNautilus nautilus) {
        ServerLevel level = (ServerLevel)nautilus.level();
        for (BehaviorControl<? super ZombieNautilus> behavior : new ArrayList<>(nautilus.getBrain().getRunningBehaviors())) {
            if (behavior instanceof ChargeAttack || behavior instanceof CountDownCooldownTicks) {
                continue;
            }
            behavior.doStop(level, nautilus, level.getGameTime());
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isChargeRunning(ZombieNautilus nautilus) {
        for (BehaviorControl<? super ZombieNautilus> behavior : nautilus.getBrain().getRunningBehaviors()) {
            if (behavior instanceof ChargeAttack) {
                return true;
            }
        }
        return false;
    }

    private static boolean isRiderTargetValid(Mob rider, Mob mount, @Nullable LivingEntity target) {
        if (target == null
                || !target.isAlive()
                || target.isRemoved()
                || target.level() != rider.level()
                || target == rider
                || target == mount) {
            return false;
        }

        if (target instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return false;
        }

        return rider.canAttack(target);
    }

    private static @Nullable Mob controllingRider(Mob mount) {
        return mount.getControllingPassenger() instanceof Mob mob ? mob : null;
    }

    private static boolean isUsableMount(ServerLevel level, Mob mount) {
        return !mount.isRemoved() && mount.isAlive() && !mount.isNoAi() && mount.level() == level;
    }

    private static boolean isFullAiTick(Mob mob) {
        int nextTickCount = mob.tickCount + 1;
        return nextTickCount <= 1 || ((nextTickCount + mob.getId()) & 1) == 0;
    }

    private static @Nullable Kind classify(Mob mount) {
        if (mount instanceof Chicken chicken && isKindEnabled(Kind.CHICKEN_JOCKEY)) {
            return classifyChicken(chicken);
        }
        if (mount.getType() == EntityType.SPIDER
                && mount instanceof Spider spider
                && isKindEnabled(Kind.SPIDER_JOCKEY)) {
            return classifySpider(spider);
        }
        if (mount.getType() == EntityType.RAVAGER
                && mount instanceof Ravager ravager
                && isKindEnabled(Kind.RAVAGER_RIDER)) {
            return classifyRavager(ravager);
        }
        if (mount.getType() == EntityType.CAMEL_HUSK
                && mount instanceof CamelHusk camel
                && isKindEnabled(Kind.CAMEL_HUSK_CARAVAN)) {
            return classifyCamelHusk(camel);
        }
        if (mount.getType() == EntityType.ZOMBIE_NAUTILUS
                && mount instanceof ZombieNautilus nautilus
                && isKindEnabled(Kind.ZOMBIE_NAUTILUS_JOCKEY)) {
            return classifyZombieNautilus(nautilus);
        }
        return null;
    }

    private static @Nullable Kind classifyChicken(Chicken chicken) {
        if (!chicken.isChickenJockey()
                || !hasUsableSpawnReason(chicken)
                || chicken.getPassengers().size() != 1) {
            return null;
        }

        Entity passenger = chicken.getFirstPassenger();
        if (!(passenger instanceof Zombie zombie)
                || !zombie.isBaby()
                || !zombie.isAlive()
                || zombie.isRemoved()
                || !hasUsableSpawnReason(zombie)
                || chicken.getControllingPassenger() != zombie) {
            return null;
        }

        return Kind.CHICKEN_JOCKEY;
    }

    private static @Nullable Kind classifySpider(Spider spider) {
        if (!hasUsableSpawnReason(spider) || spider.getPassengers().size() != 1) {
            return null;
        }

        Entity passenger = spider.getFirstPassenger();
        if (!(passenger instanceof Skeleton skeleton)
                || passenger.getType() != EntityType.SKELETON
                || !skeleton.isAlive()
                || skeleton.isRemoved()
                || !hasUsableSpawnReason(skeleton)
                || spider.getSpawnType() != skeleton.getSpawnType()
                || spider.getControllingPassenger() != skeleton) {
            return null;
        }

        return Kind.SPIDER_JOCKEY;
    }

    private static @Nullable Kind classifyRavager(Ravager ravager) {
        if (ravager.getSpawnType() != EntitySpawnReason.EVENT || ravager.getPassengers().size() != 1) {
            return null;
        }

        Entity passenger = ravager.getFirstPassenger();
        if (!(passenger instanceof Mob rider)
                || !rider.isAlive()
                || rider.isRemoved()
                || rider.getSpawnType() != EntitySpawnReason.EVENT
                || (rider.getType() != EntityType.PILLAGER
                        && rider.getType() != EntityType.EVOKER
                        && rider.getType() != EntityType.VINDICATOR)
                || !(rider instanceof Pillager || rider instanceof Evoker || rider instanceof Vindicator)
                || ravager.getControllingPassenger() != rider) {
            return null;
        }

        return Kind.RAVAGER_RIDER;
    }

    private static @Nullable Kind classifyCamelHusk(CamelHusk camel) {
        if (camel.getSpawnType() != EntitySpawnReason.NATURAL) {
            return null;
        }

        List<Entity> passengers = camel.getPassengers();
        if (passengers.isEmpty() || passengers.size() > 2) {
            return null;
        }

        if (passengers.size() == 2) {
            if (!(passengers.get(0) instanceof Husk husk)
                    || husk.getSpawnType() != EntitySpawnReason.NATURAL
                    || !(passengers.get(1) instanceof Parched parched)
                    || parched.getSpawnType() != EntitySpawnReason.NATURAL) {
                return null;
            }
        } else {
            Entity passenger = passengers.get(0);
            if (!(passenger instanceof Mob mob)
                    || mob.getSpawnType() != EntitySpawnReason.NATURAL
                    || !(passenger instanceof Husk || passenger instanceof Parched)) {
                return null;
            }
        }

        Entity first = camel.getFirstPassenger();
        if (!(first instanceof Mob firstMob)
                || !firstMob.isAlive()
                || firstMob.isRemoved()
                || camel.getControllingPassenger() != first) {
            return null;
        }

        return Kind.CAMEL_HUSK_CARAVAN;
    }

    private static @Nullable Kind classifyZombieNautilus(ZombieNautilus nautilus) {
        if (nautilus.getPassengers().size() != 1) {
            return null;
        }

        Entity passenger = nautilus.getFirstPassenger();
        if (!(passenger instanceof Drowned drowned)
                || passenger.getType() != EntityType.DROWNED
                || !drowned.isAlive()
                || drowned.isRemoved()
                || nautilus.getControllingPassenger() != drowned) {
            return null;
        }

        EntitySpawnReason reason = nautilus.getSpawnType();
        if ((reason != EntitySpawnReason.NATURAL && reason != EntitySpawnReason.STRUCTURE)
                || drowned.getSpawnType() != reason) {
            return null;
        }

        return Kind.ZOMBIE_NAUTILUS_JOCKEY;
    }

    private static boolean hasUsableSpawnReason(Mob mob) {
        EntitySpawnReason reason = mob.getSpawnType();
        return reason != null && reason != EntitySpawnReason.COMMAND;
    }

    private static boolean isKindEnabled(Kind kind) {
        if (!MobMindConfig.ENABLE_COMPOSITE_MOBS.getAsBoolean()) {
            return false;
        }

        return switch (kind) {
            case CHICKEN_JOCKEY -> MobMindConfig.ENABLE_CHICKEN_JOCKEY.getAsBoolean();
            case SPIDER_JOCKEY -> MobMindConfig.ENABLE_SPIDER_JOCKEY.getAsBoolean();
            case RAVAGER_RIDER -> MobMindConfig.ENABLE_RAVAGER_RIDER.getAsBoolean();
            case CAMEL_HUSK_CARAVAN -> MobMindConfig.ENABLE_CAMEL_HUSK_CARAVAN.getAsBoolean();
            case ZOMBIE_NAUTILUS_JOCKEY -> MobMindConfig.ENABLE_ZOMBIE_NAUTILUS_JOCKEY.getAsBoolean();
        };
    }

    private static boolean isCompositeMountType(EntityType<?> type) {
        return type == EntityType.CHICKEN
                || type == EntityType.SPIDER
                || type == EntityType.RAVAGER
                || type == EntityType.CAMEL_HUSK
                || type == EntityType.ZOMBIE_NAUTILUS;
    }

    private static LevelState levelState(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, ignored -> new LevelState());
    }

    private enum Kind {
        CHICKEN_JOCKEY,
        SPIDER_JOCKEY,
        RAVAGER_RIDER,
        CAMEL_HUSK_CARAVAN,
        ZOMBIE_NAUTILUS_JOCKEY
    }

    private static final class ActiveComposite {
        final Mob mount;
        final Kind kind;
        final Set<Mob> absorbed = Collections.newSetFromMap(new IdentityHashMap<>());
        @Nullable Mob controller;
        @Nullable Mob movementOwner;
        boolean charging;

        ActiveComposite(Mob mount, Kind kind) {
            this.mount = mount;
            this.kind = kind;
        }
    }

    private static final class LevelState {
        final Set<Mob> candidates = Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Mob> active = Collections.newSetFromMap(new IdentityHashMap<>());
    }
}
