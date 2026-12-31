package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.client.GuiEntityRender;
import com.catstope.gravityclimb.client.LeashRope;
import com.catstope.gravityclimb.client.VehicleTurn;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Unique;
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

    /**
     * 31.12: поводок повёрнутого моба. Он рисуется вместе с моделью и поворачивался вместе с ней: у коровы вверх ногами уходил
     * в небо. На время поводка возвращаем оси мира.
     * The leash of a turned mob. It is drawn together with the model and was turned with it: for an upside-down cow it went into
     * the sky. For the leash we return to the world axes.
     */
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;renderLeash(Lnet/minecraft/world/entity/Entity;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/entity/Entity;)V"))
    private void gravityClimb$leash(EntityRenderer<?> self, Entity mob, float partialTick, PoseStack pose, MultiBufferSource buffers,
                                    Entity holder, Operation<Void> original) {
        LeashRope.active = LeashRope.needed(mob, holder);
        try {
            if (!gravityClimb$turnedMob(mob)) {
                original.call(self, mob, partialTick, pose, buffers, holder);
                return;
            }
            pose.pushPose();
            VehicleTurn.undo(mob, partialTick, pose);
            original.call(self, mob, partialTick, pose, buffers, holder);
            pose.popPose();
        } finally {
            LeashRope.active = false;
        }
    }

    /**
     * 31.12: отвесный поводок с одной стороны был почти не виден - ставим крест из лент поперёк верёвки (LeashRope). Цвет и свет
     * ванильные.
     * A steep leash was almost invisible from one side - we put the cross of ribbons across the rope (LeashRope). The colour and
     * the light are vanilla.
     */
    @Inject(method = "addVertexPair", at = @At("HEAD"), cancellable = true)
    private static void gravityClimb$leashCross(VertexConsumer vc, Matrix4f pose, float x, float y, float z, int blockMob, int blockHolder,
                                                int skyMob, int skyHolder, float width, float offset, float sideX, float sideZ,
                                                int index, boolean second, CallbackInfo ci) {
        if (!LeashRope.active) {
            return;
        }
        float t = index / 24.0F;
        int light = LightTexture.pack((int) Mth.lerp(t, (float) blockMob, (float) blockHolder), (int) Mth.lerp(t, (float) skyMob, (float) skyHolder));
        float shade = index % 2 == (second ? 1 : 0) ? 0.7F : 1.0F;
        LeashRope.pair(vc, pose, x, y, z, t, second, 0.5F * shade, 0.4F * shade, 0.3F * shade, light);
        ci.cancel();
    }

    /**
     * 31.12: место поводка на шее повёрнутого моба. Ваниль сама поворачивает эту точку вокруг вертикали мира, поэтому отдаём
     * такую, которая после этого поворота попадёт на шею.
     * The place of the leash on the neck of a turned mob. Vanilla itself turns this point around the world's vertical, so we give
     * one that lands on the neck after that turn.
     */
    @WrapOperation(method = "renderLeash", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;getLeashOffset(F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$leashNeck(Entity mob, float partialTick, Operation<Vec3> original) {
        Vec3 o = original.call(mob, partialTick);
        if (!gravityClimb$turnedMob(mob)) {
            return o;
        }
        double a = mob.getPreciseBodyRotation(partialTick) * (Math.PI / 180.0) + Math.PI / 2;
        double cos = Math.cos(a), sin = Math.sin(a);
        Vec3 w = VehicleTurn.point(mob, partialTick, new Vec3(cos * o.z + sin * o.x, o.y, sin * o.z - cos * o.x));
        return new Vec3(sin * w.x - cos * w.z, w.y, cos * w.x + sin * w.z);
    }

    /**
     * Тот же отбор, что в ClimbClientEvents.onRenderPre: только у этих мобов модель повёрнута.
     * The same choice as in ClimbClientEvents.onRenderPre: only these mobs have a turned model.
     */
    @Unique
    private static boolean gravityClimb$turnedMob(Entity e) {
        return e instanceof LivingEntity && !(e instanceof Player) && !GuiEntityRender.active() && VehicleGravity.turns(e);
    }
}
