package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.client.VehicleTurn;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.MinecartRenderer;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: вагонетка рисуется повёрнутой к своему «полу» (VehicleTurn).
 * A minecart is drawn turned to its "floor" (VehicleTurn).
 */
@Mixin(MinecartRenderer.class)
public abstract class MinecartRendererMixin {

    @Inject(method = "render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0, shift = At.Shift.AFTER))
    private void gravityClimb$turn(AbstractMinecart vehicle, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light,
                                   CallbackInfo ci) {
        VehicleTurn.apply(vehicle, partialTick, pose);
    }
}
