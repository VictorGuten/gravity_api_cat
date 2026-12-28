package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Эффект «голова в блоке» (экран закрыт текстурой блока). Ваниль проверяет точки вокруг X/Z ног
 * на высоте глаз - на стене это внутри стены. У лазающего проверяем ровно точку настоящих глаз.
 * The "head in a block" effect (the screen is covered with a block texture). Vanilla checks points around the X/Z of the
 * feet at eye height - on a wall this is inside the wall. For a climbing player we check exactly the point of the real eyes.
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {

    /**
     * Найти блок, закрывающий обзор: только в точке настоящих глаз.
     * Раньше проверялись 8 точек вокруг глаз (разброс 40% ширины вдоль поверхности, как в ванили); у маленьких
     * моделей во внутреннем углу глаза почти у двух стен, и точка разброса попадала в соседнюю стену - экран
     * закрывался текстурой блока, хотя голова снаружи. Урон удушения так же проверяется в точке глаз (EntityMixin).
     * Find the block covering the view: only at the point of the real eyes. Before, 8 points around the eyes were checked (a
     * spread of 40% of the width along the surface, as in vanilla); for small models in an inner corner the eyes are almost
     * at two walls, and a spread point got into the neighbouring wall - the screen was covered with a block texture although
     * the head was outside. Suffocation damage is checked at the eye point the same way (EntityMixin).
     */
    @Inject(method = "getOverlayBlock", at = @At("HEAD"), cancellable = true)
    private static void gravityApiCat$overlayAtEye(Player player, CallbackInfoReturnable<Pair<BlockState, BlockPos>> cir) {
        if (!ClimbLogic.state(player).isVisualActive()) {
            return;
        }
        BlockPos pos = BlockPos.containing(player.getEyePosition());
        BlockState state = player.level().getBlockState(pos);
        if (state.getRenderShape() != RenderShape.INVISIBLE && state.isViewBlocking(player.level(), pos)) {
            cir.setReturnValue(Pair.of(state, pos));
        } else {
            cir.setReturnValue(null);
        }
    }

    /**
     * 20.12: огонь на экране (горишь, вид от первого лица). Ваниль рисует его снизу экрана. Когда камера повёрнута
     * вместе с игроком (стена, потолок, своя гравитация), поворачиваем картинку вокруг центра экрана так, чтобы
     * языки пламени шли вверх по МИРУ: «верх мира» переводим в координаты камеры и берём его направление на экране.
     * Смотришь почти прямо вверх или вниз - направление не определено, оставляем как есть.
     * Fire on the screen (burning, first person). Vanilla draws it at the bottom of the screen. When the camera is turned
     * together with the player (wall, ceiling, own gravity), we turn the picture around the centre of the screen so that the
     * flames go up the WORLD: "world up" is converted to camera coordinates and its direction on the screen is taken.
     * Looking almost straight up or down - the direction is undefined, it is left as is.
     */
    @Inject(method = "renderFire", at = @At("HEAD"))
    private static void gravityClimb$fireStart(net.minecraft.client.Minecraft mc, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                               CallbackInfo ci) {
        poseStack.pushPose();
        if (mc.player == null || !ClimbLogic.state(mc.player).isVisualActive() || !com.catstope.gravityclimb.Settings.turnScreenFire()) {
            return;
        }
        // 25.12: при изменённой гравитации - обычный огонь снизу экрана, если огонь горит «по телу» (Settings)
        // with changed gravity - ordinary fire at the bottom of the screen if the fire burns "with the body" (Settings)
        if (!ClimbLogic.state(mc.player).enabled && com.catstope.gravityclimb.Settings.fireWithBody()) {
            return;
        }
        org.joml.Quaternionf cam = new org.joml.Quaternionf(mc.gameRenderer.getMainCamera().rotation());
        org.joml.Vector3f up = cam.conjugate().transform(new org.joml.Vector3f(0.0F, 1.0F, 0.0F));
        if (up.x * up.x + up.y * up.y > 0.04F) {
            poseStack.mulPose(new org.joml.Quaternionf().rotationZ((float) Math.atan2(-up.x, up.y)));
        }
    }

    @Inject(method = "renderFire", at = @At("RETURN"))
    private static void gravityClimb$fireEnd(net.minecraft.client.Minecraft mc, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                             CallbackInfo ci) {
        poseStack.popPose();
    }
}
