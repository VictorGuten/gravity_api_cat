package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: куда повернуться и когда прыгнуть, чтобы дойти до точки. Ваниль считает «цель минус моя позиция» по осям мира; мобу на
 * стене подставляем такую «позицию», чтобы разность получилась в координатах его «пола».
 * Where to turn and when to jump to get to a point. Vanilla computes "target minus my position" along the world's axes; for
 * a mob on a wall we substitute such a "position" that the difference comes out in the coordinates of its "floor".
 */
@Mixin(MoveControl.class)
public abstract class MoveControlMixin {
    @Shadow @Final protected Mob mob;
    @Shadow protected double wantedX;
    @Shadow protected double wantedY;
    @Shadow protected double wantedZ;

    @Unique
    private Vec3 gravityClimb$way() {
        if (VehicleGravity.up(this.mob) == null) {
            return null;
        }
        Vec3 way = MobGravity.toBody(this.mob, new Vec3(this.wantedX, this.wantedY, this.wantedZ).subtract(this.mob.position()));
        // точка прямо над мобом или под ним: направления нет, моб крутился бы на месте - считаем, что уже пришёл
        // the point is right above or below the mob: there is no direction and the mob would spin in place - consider it has
        // arrived
        return way.x * way.x + way.z * way.z < 0.0025 ? Vec3.ZERO : way;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;getX()D"))
    private double gravityClimb$x(Mob self, Operation<Double> original) {
        Vec3 way = this.gravityClimb$way();
        return way == null ? original.call(self) : this.wantedX - way.x;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;getZ()D"))
    private double gravityClimb$z(Mob self, Operation<Double> original) {
        Vec3 way = this.gravityClimb$way();
        return way == null ? original.call(self) : this.wantedZ - way.z;
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/world/entity/Mob;getY()D"))
    private double gravityClimb$y(Mob self, Operation<Double> original) {
        Vec3 way = this.gravityClimb$way();
        return way == null ? original.call(self) : this.wantedY - way.y;
    }

    /**
     * «Застрял в блоке - прыгай»: точка ног моба на стене всегда на грани блока, он прыгал бы без остановки.
     * "Stuck in a block - jump": the feet point of a mob on a wall is always on a block face, it would jump without
     * stopping.
     */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/world/entity/Mob;getY()D"))
    private double gravityClimb$notStuck(Mob self, Operation<Double> original) {
        return VehicleGravity.up(self) == null ? original.call(self) : Double.MAX_VALUE;
    }
}
