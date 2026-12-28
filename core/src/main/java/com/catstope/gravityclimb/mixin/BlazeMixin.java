package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: ифрит: медленно опускается и подлетает к цели - по своей гравитации, а не по Y мира.
 * The blaze: sinks slowly and flies up to the target along its own gravity, not along the world's Y.
 */
@Mixin(Blaze.class)
public abstract class BlazeMixin {

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void gravityClimb$slowFall(CallbackInfo ci) {
        Blaze self = (Blaze) (Object) this;
        Direction up = MobGravity.physicsUp(self);
        if (up != Direction.UP && !self.onGround()) {
            Vec3 v = VehicleGravity.unturn(up, self.getDeltaMovement());
            if (v.y < 0.0) {
                self.setDeltaMovement(VehicleGravity.turn(up, v.multiply(1.0, 0.6, 1.0)));
            }
        }
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$notWorldFall(Vec3 v, double x, double y, double z, Operation<Vec3> original) {
        return MobGravity.physicsUp((Blaze) (Object) this) == Direction.UP ? original.call(v, x, y, z) : v;
    }

    /**
     * На сколько цель выше - вдоль своего «верха».
     * How much higher the target is - along its own "up".
     */
    @WrapOperation(method = "customServerAiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getEyeY()D"))
    private double gravityClimb$targetHeight(LivingEntity target, Operation<Double> original) {
        Blaze self = (Blaze) (Object) this;
        Direction up = MobGravity.physicsUp(self);
        return up == Direction.UP ? original.call(target)
                : self.getEyeY() + VehicleGravity.unturn(up, target.getEyePosition().subtract(self.getEyePosition())).y;
    }

    @WrapOperation(method = "customServerAiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$rise(Vec3 v, double x, double y, double z, Operation<Vec3> original) {
        Direction up = MobGravity.physicsUp((Blaze) (Object) this);
        if (up == Direction.UP) {
            return original.call(v, x, y, z);
        }
        Vec3 n = GravityField.vec(up);
        return v.add(n.scale((0.3 - v.dot(n)) * 0.3));
    }
}
