package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.projectile.windcharge.BreezeWindCharge;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: заряд вихря на стене - от настоящей головы, а не от точки ног.
 * The wind charge of a breeze on a wall starts at the real head, not at the feet point.
 */
@Mixin(BreezeWindCharge.class)
public abstract class BreezeWindChargeMixin {

    @Inject(method = "<init>(Lnet/minecraft/world/entity/monster/breeze/Breeze;Lnet/minecraft/world/level/Level;)V", at = @At("RETURN"))
    private void gravityClimb$fromHead(Breeze breeze, Level level, CallbackInfo ci) {
        ClimbLogic.placeAtEyes((BreezeWindCharge) (Object) this, breeze);
    }
}
