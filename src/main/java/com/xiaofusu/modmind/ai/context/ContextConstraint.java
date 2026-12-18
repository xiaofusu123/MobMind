package com.xiaofusu.modmind.ai.context;

import net.minecraft.world.phys.Vec3;

/**
 * A read-only hard movement boundary supplied by an event provider. The
 * Brain, its drivers and movement overlays must not place the entity outside
 * this sphere. Events that cannot guarantee the boundary must release the
 * entity back to vanilla instead of weakening it.
 */
public record ContextConstraint(String eventType, Vec3 center, double radius) {
    public boolean allows(double x, double y, double z) {
        return this.center.distanceToSqr(x, y, z) <= this.radius * this.radius;
    }

    public boolean allows(Vec3 position) {
        return this.center.distanceToSqr(position) <= this.radius * this.radius;
    }
}
