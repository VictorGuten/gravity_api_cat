package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobAim;
import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: моб смотрит в настоящие глаза игрока на стене: высоту ваниль берёт верно, а X и Z - от точки ног.
 * A mob looks into the real eyes of a player on a wall: vanilla takes the height right, but X and Z from the feet point.
 */
@Mixin(LookControl.class)
public abstract class LookControlMixin {
    @Shadow @Final protected Mob mob;
    @Shadow protected double wantedX;
    @Shadow protected double wantedY;
    @Shadow protected double wantedZ;

    /**
     * Моб на стене: углы на цель - относительно его «пола».
     * A mob on a wall: angles to the target are relative to its "floor".
     */
    @Inject(method = "getXRotD", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$pitch(CallbackInfoReturnable<Optional<Float>> cir) {
        if (VehicleGravity.up(this.mob) != null) {
            Vec3 d = this.gravityClimb$toTarget();
            cir.setReturnValue(d.lengthSqr() < 1.0E-8 ? Optional.empty() : Optional.of(MobGravity.pitch(d)));
        }
    }

    @Inject(method = "getYRotD", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$yaw(CallbackInfoReturnable<Optional<Float>> cir) {
        if (VehicleGravity.up(this.mob) != null) {
            Vec3 d = this.gravityClimb$toTarget();
            cir.setReturnValue(d.horizontalDistanceSqr() < 1.0E-8 ? Optional.empty() : Optional.of(MobGravity.yaw(d)));
        }
    }

    @Unique
    private Vec3 gravityClimb$toTarget() {
        return MobGravity.toBody(this.mob, new Vec3(this.wantedX, this.wantedY, this.wantedZ).subtract(this.mob.getEyePosition()));
    }

    @WrapOperation(method = {"setLookAt(Lnet/minecraft/world/entity/Entity;)V", "setLookAt(Lnet/minecraft/world/entity/Entity;FF)V"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
    private double gravityClimb$eyeX(Entity target, Operation<Double> original) {
        return MobAim.turned(target) ? target.getEyePosition().x : original.call(target);
    }

    @WrapOperation(method = {"setLookAt(Lnet/minecraft/world/entity/Entity;)V", "setLookAt(Lnet/minecraft/world/entity/Entity;FF)V"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
    private double gravityClimb$eyeZ(Entity target, Operation<Double> original) {
        return MobAim.turned(target) ? target.getEyePosition().z : original.call(target);
    }
}
