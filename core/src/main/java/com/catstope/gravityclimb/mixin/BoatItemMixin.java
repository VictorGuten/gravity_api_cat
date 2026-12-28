package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: лодку можно поставить на стену зоны - поворачиваем её до проверки «хватает ли места».
 * A boat can be placed on a zone's wall - it is turned before the "is there enough room" check.
 */
@Mixin(BoatItem.class)
public abstract class BoatItemMixin {

    @WrapOperation(method = "use", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean gravityClimb$placeOnWall(Level level, Entity boat, AABB box, Operation<Boolean> original,
                                             @Local(argsOnly = true) Player player) {
        if (boat instanceof Boat b) {
            VehicleGravity.place(b, player);
            box = b.getBoundingBox().deflate(1.0E-6);
        }
        return original.call(level, boat, box);
    }
}
