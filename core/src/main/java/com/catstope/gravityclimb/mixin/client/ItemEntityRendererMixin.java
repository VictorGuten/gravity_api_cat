package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.zone.GravityField;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.world.entity.item.ItemEntity;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: выброшенный предмет рисуется повёрнутым к своему «полу»: висит над ним, покачивается от него и крутится вокруг
 * своей вертикали. Крутим вокруг середины хитбокса (он кубический), дальше ваниль рисует как обычно.
 * A dropped item is drawn turned to its "floor": it hangs above it, bobs away from it and spins around its own vertical. We
 * turn around the middle of the hitbox (it is a cube), then vanilla draws as usual.
 */
@Mixin(ItemEntityRenderer.class)
public abstract class ItemEntityRendererMixin {

    @Inject(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER))
    private void gravityClimb$turn(ItemEntity item, float yaw, float partialTick, PoseStack pose, MultiBufferSource buffers, int light,
                                   CallbackInfo ci) {
        Quaternionf turn = GravityField.renderTurn(item, partialTick);
        if (turn != null) {
            float half = item.getBbHeight() * 0.5F;
            pose.translate(0.0F, half, 0.0F);
            pose.mulPose(turn);
            pose.translate(0.0F, -half, 0.0F);
        }
    }
}
