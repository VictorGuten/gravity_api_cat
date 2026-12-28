package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 21.12: моб достаёт до игрока на штуке Create, если его зона удара касается повёрнутого хитбокса, а не ровного.
 * A mob reaches a player on a Create contraption if its attack area touches the turned hitbox, not the straight one.
 */
@Mixin(Mob.class)
public abstract class MobMixin {
    @Shadow
    protected abstract AABB getAttackBoundingBox();

    /**
     * 25.12: моб на стене поворачивается к цели относительно своего «пола».
     * A mob on a wall turns to the target relative to its "floor".
     */
    @Inject(method = "lookAt(Lnet/minecraft/world/entity/Entity;FF)V", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$lookAt(net.minecraft.world.entity.Entity target, float maxYaw, float maxPitch,
                                     org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        Mob self = (Mob) (Object) this;
        if (com.catstope.gravityclimb.zone.VehicleGravity.up(self) != null) {
            net.minecraft.world.phys.Vec3 to = target instanceof LivingEntity ? target.getEyePosition() : target.getBoundingBox().getCenter();
            net.minecraft.world.phys.Vec3 d = com.catstope.gravityclimb.zone.MobGravity.toBody(self, to.subtract(self.getEyePosition()));
            self.setXRot(net.minecraft.util.Mth.approachDegrees(self.getXRot(), com.catstope.gravityclimb.zone.MobGravity.pitch(d), maxPitch));
            self.setYRot(net.minecraft.util.Mth.approachDegrees(self.getYRot(), com.catstope.gravityclimb.zone.MobGravity.yaw(d), maxYaw));
            ci.cancel();
        }
    }

    /**
     * 25.12: горение на солнце: видно ли небо от настоящих глаз (ваниль берёт X и Z от ног - у моба на стене это внутри стены).
     * Burning in the sun: whether the sky is seen from the real eyes (vanilla takes X and Z from the feet - for a mob on a
     * wall this is inside the wall).
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "isSunBurnTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private net.minecraft.core.BlockPos gravityClimb$sun(double x, double y, double z,
                                                         com.llamalad7.mixinextras.injector.wrapoperation.Operation<net.minecraft.core.BlockPos> original) {
        Mob self = (Mob) (Object) this;
        return com.catstope.gravityclimb.zone.VehicleGravity.up(self) == null ? original.call(x, y, z)
                : net.minecraft.core.BlockPos.containing(self.getEyePosition());
    }

    @Inject(method = "isWithinMeleeAttackRange", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$reach(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        ClimbLogic.AlignedBox box = ClimbLogic.realBox(target);
        net.minecraft.core.Direction own = com.catstope.gravityclimb.zone.MobAim.up((Mob) (Object) this);
        // цель стоит на другом «полу», чем моб
        // the target stands on another "floor" than the mob
        boolean onWall = com.catstope.gravityclimb.zone.MobAim.up(target) != own;
        boolean selfTurned = com.catstope.gravityclimb.zone.VehicleGravity.up((Mob) (Object) this) != null;
        if (box == null && !onWall && !selfTurned) {
            return;
        }
        AABB reach = this.getAttackBoundingBox();
        if (onWall) {
            // 25.12: ваниль тянется только вбок - до игрока на стене чуть выше головы моб не доставал
            // vanilla reaches only sideways - a mob could not reach a player on a wall slightly above its head
            reach = reach.expandTowards(com.catstope.gravityclimb.zone.GravityField.vec(own).scale(com.catstope.gravityclimb.Settings.mobReachUp()));
        }
        if (selfTurned) {
            // моб сам на стене: «вбок» для него - и по высоте мира
            // the mob itself is on a wall: "sideways" for it includes the world's height
            reach = reach.inflate(0.0, 0.8, 0.0);
        }
        cir.setReturnValue(box != null ? ClimbLogic.realBoxTouches(box, reach) : reach.intersects(target.getHitbox()));
    }
}
