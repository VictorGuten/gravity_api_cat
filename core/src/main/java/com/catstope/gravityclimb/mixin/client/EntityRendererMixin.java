package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Ник лазающего игрока рисуется внутри поворота модели (поэтому висит над головой по его «верху»),
 * но должен смотреть на камеру ровно: в повороте «лицом к камере» убираем поворот модели.
 * The name tag of a climbing player is drawn inside the model's turn (that is why it hangs above the head along his "up"),
 * but it must face the camera straight: the model's turn is removed from the "facing the camera" rotation.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {

    /**
     * Поворот ника «лицом к камере» с учётом поворота модели: обратная рамка * ориентация камеры.
     * The "facing the camera" rotation of the name tag with the model's turn taken into account: inverse frame * camera
     * orientation.
     */
    @ModifyArg(method = "renderNameTag",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V"))
    private Quaternionf gravityApiCat$faceCamera(Quaternionf cameraOrientation, @Local(argsOnly = true) Entity entity) {
        if (entity instanceof Player p) {
            ClimbState s = ClimbLogic.state(p);
            if (s.renderPushed) {
                return new Quaternionf(s.renderFrameCache).conjugate().mul(cameraOrientation);
            }
        }
        return cameraOrientation;
    }
}
