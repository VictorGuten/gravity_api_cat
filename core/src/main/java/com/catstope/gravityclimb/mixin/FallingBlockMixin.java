package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.FallingBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: стоящий песок, гравий, наковальня, подозрительный песок: пусто ли - смотрят со стороны гравитации зоны, а не снизу.
 * Standing sand, gravel, anvil, suspicious sand: whether it is empty is checked on the side of the zone's gravity, not
 * below.
 */
@Mixin({FallingBlock.class, BrushableBlock.class})
public abstract class FallingBlockMixin {

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$fallSide(BlockPos pos, Operation<BlockPos> original, @Local(argsOnly = true) ServerLevel level) {
        Direction g = GravityField.blockFall(level, pos);
        return g == Direction.DOWN ? original.call(pos) : pos.relative(g);
    }

    /**
     * Пылинки под блоком - только если он и правда может упасть.
     * Dust under the block - only if it can really fall.
     */
    @WrapOperation(method = "animateTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$dustSide(BlockPos pos, Operation<BlockPos> original, @Local(argsOnly = true) Level level) {
        Direction g = GravityField.blockFall(level, pos);
        return g == Direction.DOWN ? original.call(pos) : pos.relative(g);
    }
}
