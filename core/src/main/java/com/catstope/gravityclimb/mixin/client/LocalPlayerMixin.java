package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Ваниль выталкивает своего игрока из блоков, считая хитбокс вертикальным вокруг точки ног.
 * На стене точка ног лежит на поверхности стены - это выглядело бы как «внутри блока».
 * Vanilla pushes the local player out of blocks, taking the hitbox for a vertical one around the feet point. On a wall the
 * feet point lies on the wall's surface - it would look like "inside a block".
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    /**
     * Не выталкивать, пока хитбокс повёрнут.
     * Do not push out while the hitbox is turned.
     */
    @Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$noPushOut(double x, double z, CallbackInfo ci) {
        if (ClimbLogic.state((LocalPlayer) (Object) this).boxAxis != Direction.UP) {
            ci.cancel();
        }
    }

    /**
     * Полёт креатива: Пробел/Shift прибавляют скорость по Y мира (единственный setDeltaMovement в aiStep).
     * При своей гравитации - по её оси.
     * Creative flight: Space/Shift add speed along the world's Y (the only setDeltaMovement in aiStep). With own gravity -
     * along its axis.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void gravityApiCat$flyUpDown(LocalPlayer self, net.minecraft.world.phys.Vec3 motion,
                                         com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        original.call(self, com.catstope.gravityclimb.climb.GravityLogic.reorientImpulse(self, self.getDeltaMovement(), motion));
    }

    /**
     * Shift в воде (sinkInFluid) тянет вниз по Y мира. При своей гравитации - к «полу» гравитации.
     * Shift in water (sinkInFluid) pulls down the world's Y. With own gravity - towards the "floor" of gravity.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;sinkInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)V"))
    private void gravityApiCat$sinkInFluid(LocalPlayer self, net.neoforged.neoforge.fluids.FluidType type,
                                           com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        net.minecraft.world.phys.Vec3 before = self.getDeltaMovement();
        original.call(self, type);
        self.setDeltaMovement(com.catstope.gravityclimb.climb.GravityLogic.reorientImpulse(self, before, self.getDeltaMovement()));
    }
}
