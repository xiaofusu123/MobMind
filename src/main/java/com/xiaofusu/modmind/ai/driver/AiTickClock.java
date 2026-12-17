package com.xiaofusu.modmind.ai.driver;

import net.minecraft.world.entity.Mob;

/**
 * Mirrors the full/half AI tick split in Mob.serverAiStep using the tickCount
 * value visible while the entity AI (and the Brain host) is running.
 */
final class AiTickClock {
    private AiTickClock() {
    }

    static boolean isFullAiTick(Mob mob) {
        int parity = mob.tickCount + mob.getId();
        return parity % 2 == 0 || mob.tickCount <= 1;
    }
}
