package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.client.GuiEntityRender;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Модель игрока в инвентаре рисуется ровно, как в ванилле, даже во время лазания.
 * The player model in the inventory is drawn straight, as in vanilla, even while climbing.
 */
@Mixin(InventoryScreen.class)
public abstract class InventoryScreenMixin {

    /**
     * Начало отрисовки модели в инвентаре.
     * Start of drawing the model in the inventory.
     */
    @Inject(method = "renderEntityInInventory", at = @At("HEAD"))
    private static void gravityApiCat$begin(GuiGraphics graphics, float x, float y, float scale, Vector3f translate,
                                            Quaternionf pose, Quaternionf cameraOrientation, LivingEntity entity, CallbackInfo ci) {
        GuiEntityRender.begin();
    }

    /**
     * Конец отрисовки модели в инвентаре.
     * End of drawing the model in the inventory.
     */
    @Inject(method = "renderEntityInInventory", at = @At("RETURN"))
    private static void gravityApiCat$end(GuiGraphics graphics, float x, float y, float scale, Vector3f translate,
                                          Quaternionf pose, Quaternionf cameraOrientation, LivingEntity entity, CallbackInfo ci) {
        GuiEntityRender.end();
    }
}
