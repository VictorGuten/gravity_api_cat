package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobAim;
import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: мобы со своей гравитацией (MobGravity): поворот тела, ходьба и прыжок в «ровных» координатах, отбрасывание, зрение.
 * Mobs with their own gravity (MobGravity): body turning, walking and jumping in "straight" coordinates, knockback, sight.
 */
@Mixin(LivingEntity.class)
public abstract class LivingZoneMixin {
    @Shadow
    protected abstract void updateWalkAnimation(float distance);

    @Inject(method = "tick", at = @At("HEAD"))
    private void gravityClimb$turnToGravity(CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (VehicleGravity.turns(self)) {
            VehicleGravity.tick(self);
        }
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;travel(Lnet/minecraft/world/phys/Vec3;)V"))
    private void gravityClimb$walk(LivingEntity self, Vec3 input, Operation<Void> original) {
        MobGravity.local(self, () -> original.call(self, input));
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;travelRidden(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/Vec3;)V"))
    private void gravityClimb$ridden(LivingEntity self, Player rider, Vec3 input, Operation<Void> original) {
        MobGravity.local(self, () -> original.call(self, rider, input));
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;jumpFromGround()V"))
    private void gravityClimb$jump(LivingEntity self, Operation<Void> original) {
        MobGravity.local(self, () -> original.call(self));
    }

    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;jumpInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)V"))
    private void gravityClimb$swimUp(LivingEntity self, FluidType type, Operation<Void> original) {
        MobGravity.local(self, () -> original.call(self, type));
    }

    /**
     * Отбрасывание - вдоль своего «пола» и немного вверх от него.
     * Knockback - along its own "floor" and slightly up from it.
     */
    @WrapMethod(method = "knockback")
    private void gravityClimb$knock(double strength, double x, double z, Operation<Void> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        Direction up = MobGravity.physicsUp(self);
        if (up == Direction.UP) {
            original.call(strength, x, z);
            return;
        }
        Vec3 from = MobGravity.knockFrom(self, up, x, z);
        MobGravity.local(self, () -> original.call(strength, from.x, from.z));
    }

    /**
     * Ноги шагают от движения вдоль своего «пола».
     * The legs step by the movement along its own "floor".
     */
    @Inject(method = "calculateEntityAnimation", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$legs(boolean includeHeight, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (VehicleGravity.up(self) != null) {
            this.updateWalkAnimation((float) MobGravity.walked(self));
            ci.cancel();
        }
    }

    /**
     * Видит ли моб цель: от настоящих глаз до настоящих глаз (ваниль берёт X и Z от точек ног).
     * Whether a mob sees the target: from real eyes to real eyes (vanilla takes X and Z from the feet points).
     */
    @Inject(method = "hasLineOfSight", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$sees(Entity target, CallbackInfoReturnable<Boolean> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (target.level() != self.level() || (VehicleGravity.up(self) == null && VehicleGravity.up(target) == null
                && !MobAim.turned(self) && !MobAim.turned(target))) {
            return;
        }
        Vec3 from = self.getEyePosition(), to = target.getEyePosition();
        cir.setReturnValue(from.distanceTo(to) <= 128.0 && self.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, self)).getType() == HitResult.Type.MISS);
    }

    /**
     * Место всадника: у живых существ в ванилле своя версия этого метода, без поворота всадник сидел сбоку от лошади.
     * The rider's place: living creatures have their own version of this method in vanilla; without turning it the rider sat
     * at the side of the horse.
     */
    @Inject(method = "getPassengerRidingPosition", at = @At("RETURN"), cancellable = true)
    private void gravityClimb$saddle(Entity passenger, CallbackInfoReturnable<Vec3> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        Direction up = VehicleGravity.up(self);
        if (up != null) {
            cir.setReturnValue(self.position().add(VehicleGravity.turn(up, cir.getReturnValue().subtract(self.position()))));
        }
    }

    /**
     * Слезть с лошади и т.п. на стене - рядом на ту же стену.
     * Getting off a horse and the like on a wall - nearby on the same wall.
     */
    @WrapOperation(method = "dismountVehicle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getDismountLocationForPassenger(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$dismount(Entity vehicle, LivingEntity passenger, Operation<Vec3> original) {
        return passenger instanceof Player p ? VehicleGravity.dismount(vehicle, p).orElseGet(() -> original.call(vehicle, passenger))
                : original.call(vehicle, passenger);
    }
}
