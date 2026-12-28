package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.TurnedRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: высота «пола» (плиты, ступеньки) в повёрнутой картинке - по форме блока с нужной стороны.
 * Height of the "floor" (slabs, stairs) in the turned picture - by the block's shape on the right side.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin {

    @Inject(method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D", at = @At("HEAD"), cancellable = true)
    private static void gravityClimb$turnedFloor(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Double> cir) {
        if (level instanceof TurnedRegion turned) {
            cir.setReturnValue(turned.floorLevel(pos));
        }
    }
}
