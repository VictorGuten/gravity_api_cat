package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: взрывное зелье ищет цели на 4 блока вбок и на 2 вверх и вниз - считаем это от «пола» зоны, а не по Y мира.
 * A splash potion looks for targets 4 blocks sideways and 2 up and down - counted from the zone's "floor", not along the
 * world's Y.
 */
@Mixin(ThrownPotion.class)
public abstract class ThrownPotionMixin {

    @WrapOperation(method = {"applySplash", "applyWater"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/AABB;inflate(DDD)Lnet/minecraft/world/phys/AABB;"))
    private AABB gravityClimb$splash(AABB box, double side, double height, double side2, Operation<AABB> original) {
        Direction g = GravityField.sideways((ThrownPotion) (Object) this);
        Direction.Axis axis = g == null ? Direction.Axis.Y : g.getAxis();
        return switch (axis) {
            case X -> original.call(box, height, side, side2);
            case Y -> original.call(box, side, height, side2);
            case Z -> original.call(box, side, side2, height);
        };
    }
}
