package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: вагонетка вне рельсов поворачивается к своей гравитации (VehicleGravity). Тяжесть и «земля» - в EntityZoneMixin.
 * A minecart off the rails turns to its gravity (VehicleGravity). Gravity and "ground" are in EntityZoneMixin.
 */
@Mixin(AbstractMinecart.class)
public abstract class AbstractMinecartMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void gravityClimb$turnToGravity(CallbackInfo ci) {
        VehicleGravity.tick((AbstractMinecart) (Object) this);
    }

    /**
     * Ваниль крутит вагонетку по движению в X/Z мира - повёрнутую это вертело бы при каждом падении.
     * Vanilla turns a minecart along its movement in the world's X/Z - a turned one would spin on every fall.
     */
    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;setYRot(F)V"))
    private boolean gravityClimb$keepYaw(AbstractMinecart self, float yaw) {
        return VehicleGravity.up(self) == null;
    }

    @Inject(method = "getDismountLocationForPassenger", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$dismount(LivingEntity passenger, CallbackInfoReturnable<Vec3> cir) {
        if (passenger instanceof Player p) {
            VehicleGravity.dismount((AbstractMinecart) (Object) this, p).ifPresent(cir::setReturnValue);
        }
    }
}
