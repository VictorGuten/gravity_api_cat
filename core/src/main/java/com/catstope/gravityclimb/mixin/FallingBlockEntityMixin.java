package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.FallingBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: летящий песок, гравий, наковальня: приземляясь, проверяют опору со стороны гравитации зоны, а не снизу.
 * Flying sand, gravel, anvil: when landing they check for support on the side of the zone's gravity, not below.
 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockEntityMixin {

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$support(BlockPos pos, Operation<BlockPos> original) {
        Direction g = GravityField.sideways((FallingBlockEntity) (Object) this);
        return g == null ? original.call(pos) : pos.relative(g);
    }
}
