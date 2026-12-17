package com.xiaofusu.modmind.ai;

import net.minecraft.world.entity.Mob;

/**
 * Post-MoveControl movement contribution (Boids separation, leader anchor or
 * similar bounded components). Overlays run after the vanilla MoveControl has
 * produced its output and before LivingEntity travel.
 */
public interface MovementOverlay {
    void apply(Mob mob);
}
