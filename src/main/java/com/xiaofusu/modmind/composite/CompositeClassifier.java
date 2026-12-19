package com.xiaofusu.modmind.composite;

import java.util.List;

import com.xiaofusu.modmind.MobMindConfig;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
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
import org.jspecify.annotations.Nullable;

/** Classifies the supported vanilla rider/mount combinations. */
final class CompositeClassifier {
    private CompositeClassifier() {
    }

    static CompositeControl.@Nullable Kind classify(Mob mount) {
        if (mount instanceof Chicken chicken && isKindEnabled(CompositeControl.Kind.CHICKEN_JOCKEY)) {
            return classifyChicken(chicken);
        }
        if (mount.getType() == EntityType.SPIDER
                && mount instanceof Spider spider
                && isKindEnabled(CompositeControl.Kind.SPIDER_JOCKEY)) {
            return classifySpider(spider);
        }
        if (mount.getType() == EntityType.RAVAGER
                && mount instanceof Ravager ravager
                && isKindEnabled(CompositeControl.Kind.RAVAGER_RIDER)) {
            return classifyRavager(ravager);
        }
        if (mount.getType() == EntityType.CAMEL_HUSK
                && mount instanceof CamelHusk camel
                && isKindEnabled(CompositeControl.Kind.CAMEL_HUSK_CARAVAN)) {
            return classifyCamelHusk(camel);
        }
        if (mount.getType() == EntityType.ZOMBIE_NAUTILUS
                && mount instanceof ZombieNautilus nautilus
                && isKindEnabled(CompositeControl.Kind.ZOMBIE_NAUTILUS_JOCKEY)) {
            return classifyZombieNautilus(nautilus);
        }
        return null;
    }

    static boolean isCompositeMountType(EntityType<?> type) {
        return type == EntityType.CHICKEN
                || type == EntityType.SPIDER
                || type == EntityType.RAVAGER
                || type == EntityType.CAMEL_HUSK
                || type == EntityType.ZOMBIE_NAUTILUS;
    }

    private static CompositeControl.@Nullable Kind classifyChicken(Chicken chicken) {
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

        return CompositeControl.Kind.CHICKEN_JOCKEY;
    }

    private static CompositeControl.@Nullable Kind classifySpider(Spider spider) {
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

        return CompositeControl.Kind.SPIDER_JOCKEY;
    }

    private static CompositeControl.@Nullable Kind classifyRavager(Ravager ravager) {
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

        return CompositeControl.Kind.RAVAGER_RIDER;
    }

    private static CompositeControl.@Nullable Kind classifyCamelHusk(CamelHusk camel) {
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

        return CompositeControl.Kind.CAMEL_HUSK_CARAVAN;
    }

    private static CompositeControl.@Nullable Kind classifyZombieNautilus(ZombieNautilus nautilus) {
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

        return CompositeControl.Kind.ZOMBIE_NAUTILUS_JOCKEY;
    }

    private static boolean hasUsableSpawnReason(Mob mob) {
        EntitySpawnReason reason = mob.getSpawnType();
        return reason != null && reason != EntitySpawnReason.COMMAND;
    }

    private static boolean isKindEnabled(CompositeControl.Kind kind) {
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
}

