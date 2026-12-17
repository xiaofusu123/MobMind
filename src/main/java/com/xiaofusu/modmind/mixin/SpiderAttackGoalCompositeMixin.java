package com.xiaofusu.modmind.mixin;

import com.xiaofusu.modmind.composite.CompositeControl;

import net.minecraft.world.entity.PathfinderMob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Spider.SpiderAttackGoal.canUse() has an extra !isVehicle() check. The
 * composite layer isolates the original spider jockey only; custom riders do
 * not reach this path.
 */
@Mixin(targets = "net.minecraft.world.entity.monster.spider.Spider$SpiderAttackGoal")
public abstract class SpiderAttackGoalCompositeMixin {
    @Redirect(
            method = "canUse",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/PathfinderMob;isVehicle()Z"))
    private boolean mobmind$allowCompositeSpiderAttack(PathfinderMob spider) {
        return spider.isVehicle() && !CompositeControl.isActiveSpider(spider);
    }
}
