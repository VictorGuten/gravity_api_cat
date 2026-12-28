package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: лодка со своей гравитацией (VehicleGravity): поворот, «земля», скольжение и вёсла вдоль своего «пола», высадка.
 * Боком она не плавает: вода для неё - как воздух.
 * A boat with its own gravity (VehicleGravity): turning, "ground", sliding and paddles along its "floor", getting out. It
 * does not float sideways: water is like air for it.
 */
@Mixin(Boat.class)
public abstract class BoatMixin {
    @Shadow private float invFriction;
    @Shadow private float landFriction;
    @Shadow private float deltaRotation;
    @Shadow private Boat.Status status;

    @Inject(method = "tick", at = @At("HEAD"))
    private void gravityClimb$turnToGravity(CallbackInfo ci) {
        VehicleGravity.tick((Boat) (Object) this);
    }

    /**
     * Стоит на «полу» или в воздухе - по своей гравитации.
     * Stands on the "floor" or is in the air - by its own gravity.
     */
    @Inject(method = "getStatus", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$status(CallbackInfoReturnable<Boat.Status> cir) {
        Boat self = (Boat) (Object) this;
        Direction g = GravityField.sideways(self);
        if (g != null) {
            float f = VehicleGravity.friction(self, g);
            if (f > 0.0F) {
                this.landFriction = f;
                // стоит: иначе высота, накопленная в полёте с игроком, ломала лодку при высадке
                // standing: otherwise the height accumulated in flight with the player broke the boat on getting out
                self.resetFallDistance();
            }
            cir.setReturnValue(f > 0.0F ? Boat.Status.ON_LAND : Boat.Status.IN_AIR);
        }
    }

    /**
     * Тяжесть и трение: ванильные числа для воздуха и земли, но «вниз» - своё.
     * Gravity and friction: vanilla numbers for air and ground, but "down" is its own.
     */
    @Inject(method = "floatBoat", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$slide(CallbackInfo ci) {
        Boat self = (Boat) (Object) this;
        GravityField.Pull pull = GravityField.of(self);
        if (pull == null || pull.direction() == Direction.DOWN) {
            return;
        }
        if (this.status == Boat.Status.ON_LAND) {
            this.invFriction = this.landFriction;
            if (self.getControllingPassenger() instanceof Player) {
                this.landFriction /= 2.0F;
            }
        } else {
            this.invFriction = 0.9F;
        }
        Vec3 down = GravityField.vec(pull.direction());
        Vec3 v = self.getDeltaMovement();
        double along = v.dot(down);
        Vec3 across = v.subtract(down.scale(along)).scale(this.invFriction);
        self.setDeltaMovement(across.add(down.scale(along + self.getGravity() * pull.strength())));
        this.deltaRotation *= this.invFriction;
        ci.cancel();
    }

    /**
     * Обычный «низ», но другая сила: и тяжесть, и выталкивание водой - вместе, чтобы осадка не менялась.
     * The normal "down" but another strength: both gravity and buoyancy together, so that the draught does not change.
     */
    @ModifyExpressionValue(method = "floatBoat", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/Boat;getGravity()D"),
            @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/Boat;getDefaultGravity()D")})
    private double gravityClimb$strength(double gravity) {
        GravityField.Pull pull = GravityField.of((Boat) (Object) this);
        return pull == null ? gravity : gravity * pull.strength();
    }

    /**
     * Вёсла толкают вдоль своего «пола».
     * The paddles push along its own "floor".
     */
    @WrapOperation(method = "controlBoat", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$paddle(Vec3 v, double x, double y, double z, Operation<Vec3> original) {
        Direction up = VehicleGravity.up((Boat) (Object) this);
        return up == null ? original.call(v, x, y, z) : v.add(VehicleGravity.turn(up, new Vec3(x, y, z)));
    }

    @Inject(method = "getDismountLocationForPassenger", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$dismount(LivingEntity passenger, CallbackInfoReturnable<Vec3> cir) {
        if (passenger instanceof Player p) {
            VehicleGravity.dismount((Boat) (Object) this, p).ifPresent(cir::setReturnValue);
        }
    }
}
