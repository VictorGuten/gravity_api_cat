package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.BodyRotationControl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: тело моба на стене поворачивается по ходу, даже если он идёт вверх или вниз по миру.
 * The body of a mob on a wall turns along its movement even if it walks up or down the world.
 */
@Mixin(BodyRotationControl.class)
public abstract class BodyRotationControlMixin {
    @Shadow @Final private Mob mob;

    @Inject(method = "isMoving", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$moving(CallbackInfoReturnable<Boolean> cir) {
        if (VehicleGravity.up(this.mob) != null) {
            cir.setReturnValue(MobGravity.walked(this.mob) > 5.0E-4);
        }
    }
}
