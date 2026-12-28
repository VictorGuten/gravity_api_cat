package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: трение и отскок предмета, опыта, динамита и падающего блока - вдоль «пола» зоны, чтобы на стене они
 * останавливались так же, как на полу.
 * Friction and bounce of an item, experience, TNT and a falling block - along the zone's "floor", so that on a wall they
 * stop the same way as on the floor.
 */
@Mixin({ItemEntity.class, ExperienceOrb.class, PrimedTnt.class, FallingBlockEntity.class})
public abstract class FallingThingsMixin {

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;multiply(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$zoneFriction(Vec3 v, double x, double y, double z, Operation<Vec3> original) {
        Entity self = (Entity) (Object) this;
        return GravityField.sideways(self) == null ? original.call(v, x, y, z) : GravityField.multiply(self, v, x, y);
    }
}
