package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.MobAim;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.SmallFireball;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: огненный шар ифрита. Ваниль берёт X и Z от точки ног - на стене шар вылетал из-под ног, а цель на стене ифрит
 * искал у её ног. Старт и прицел - от середины тела, старт на полблока выше неё вдоль своего «верха» (как в ванилле).
 * The blaze's fireball. Vanilla takes X and Z from the feet point - on a wall the ball flew out from under the feet, and the
 * blaze looked for a target on a wall at its feet. The start and the aim are from the middle of the body, the start is half
 * a block above it along its own "up" (as in vanilla).
 */
@Mixin(targets = "net.minecraft.world.entity.monster.Blaze$BlazeAttackGoal")
public abstract class BlazeAttackGoalMixin {
    @Shadow @Final private Blaze blaze;

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double gravityClimb$targetX(LivingEntity target, Operation<Double> original) {
        return MobAim.turned(target) ? target.getBoundingBox().getCenter().x : original.call(target);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/entity/LivingEntity;getY(D)D"))
    private double gravityClimb$targetY(LivingEntity target, double part, Operation<Double> original) {
        return MobAim.turned(target) ? target.getBoundingBox().getCenter().y : original.call(target, part);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double gravityClimb$targetZ(LivingEntity target, Operation<Double> original) {
        return MobAim.turned(target) ? target.getBoundingBox().getCenter().z : original.call(target);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/monster/Blaze;getX()D"))
    private double gravityClimb$ownX(Blaze self, Operation<Double> original) {
        return VehicleGravity.up(self) == null ? original.call(self) : self.getBoundingBox().getCenter().x;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/monster/Blaze;getZ()D"))
    private double gravityClimb$ownZ(Blaze self, Operation<Double> original) {
        return VehicleGravity.up(self) == null ? original.call(self) : self.getBoundingBox().getCenter().z;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/SmallFireball;setPos(DDD)V"))
    private void gravityClimb$start(SmallFireball ball, double x, double y, double z, Operation<Void> original) {
        Direction up = VehicleGravity.up(this.blaze);
        if (up == null) {
            original.call(ball, x, y, z);
            return;
        }
        Vec3 at = this.blaze.getBoundingBox().getCenter().add(GravityField.vec(up).scale(0.5));
        original.call(ball, at.x, at.y, at.z);
        ball.setOldPosAndRot();
    }
}
