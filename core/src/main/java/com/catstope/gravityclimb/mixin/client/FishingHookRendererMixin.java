package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.FishingHookRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Миксин в отрисовку поплавка удочки.
 *
 * 1. Леска начинается у руки лазающего игрока, а не в стороне (вид от 3-го лица и у других игроков).
 * 2. Картинка поплавка стоит ровно по миру, когда смотрит лазающий игрок (на потолке поплавок был вверх ногами).
 * Mixin into drawing the bobber.
 *
 * 1. The line starts at the hand of a climbing player, not beside it (third person and other players).
 * 2. The picture of the bobber stands straight in the world when a climbing player looks at it (on a ceiling the bobber was
 * upside down).
 */
@Mixin(FishingHookRenderer.class)
public abstract class FishingHookRendererMixin {

    /**
     * getPlayerHandPos(): ванильный сдвиг руки от глаз, но в локальной рамке, повёрнутый в мир.
     *
     * Зачем: в виде от 3-го лица ваниль считает точку руки сдвигом от глаз по мировым осям через поворот тела.
     * У нас поворот тела локальный, а модель повёрнута рамкой - поэтому тот же сдвиг нужно повернуть рамкой.
     * Вид от 1-го лица не трогаем: там ваниль берёт оси камеры, а их CameraMixin уже повернул.
     *
     * getPlayerHandPos(): the vanilla offset of the hand from the eyes, but in the local frame, turned to the world.
     * Why: in third person vanilla computes the hand point as an offset from the eyes along the world's axes through the
     * body turn. Our body turn is local, and the model is turned by the frame - so the same offset must be turned by the
     * frame. First person is not touched: vanilla takes the camera axes there, and CameraMixin has already turned them.
     */
    @Inject(method = "getPlayerHandPos", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$handPos(Player player, float handAngle, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.getCameraType().isFirstPerson() && player == mc.player) {
            return; // 1-е лицо: оси камеры уже повёрнуты / first person: the camera axes are already turned
        }
        Quaternionf frame = ClimbLogic.renderFrame(player, partialTick);
        if (frame == null) {
            return; // рамка ровная - ваниль / the frame is straight - vanilla
        }
        // те же числа, что в ванилле
        // the same numbers as in vanilla
        int arm = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        if (!player.getMainHandItem().canPerformAction(ItemAbilities.FISHING_ROD_CAST)) {
            arm = -arm; // удочка во второй руке / the rod is in the other hand
        }
        float body = Mth.lerp(partialTick, player.yBodyRotO, player.yBodyRot) * Mth.DEG_TO_RAD;
        float sin = Mth.sin(body);
        float cos = Mth.cos(body);
        float scale = player.getScale();
        float side = arm * 0.35F * scale;
        float forward = 0.8F * scale;
        float crouch = player.isCrouching() ? -0.1875F : 0.0F;
        Vector3f offset = new Vector3f(-cos * side - sin * forward, crouch - 0.45F * scale, -sin * side + cos * forward);
        frame.transform(offset);
        Vec3 eye = player.getEyePosition(partialTick);
        // 31.12: при плавной камере модель впереди рамки - рука вместе с ней / with the smooth camera the model is ahead of the frame - the hand goes with it
        cir.setReturnValue(ClimbLogic.onModel(player, partialTick, eye.add(offset.x, offset.y, offset.z)));
    }

    /**
     * Смотрит ли в этом кадре лазающий игрок (камера с креном). Ставится в начале render().
     * Whether a climbing player (a camera with roll) is looking in this frame. Set at the start of render().
     */
    @Unique
    private boolean gravityApiCat$cameraRolled;

    /**
     * Последний поворот картинки по горизонтали - на случай, если смотреть строго вверх или вниз.
     * The last horizontal turn of the picture - in case of looking straight up or down.
     */
    @Unique
    private float gravityApiCat$lastYaw;

    /**
     * Начало отрисовки поплавка: запомнить, повёрнута ли камера рамкой лазающего игрока.
     * Start of drawing the bobber: remember whether the camera is turned by a climbing player's frame.
     */
    @Inject(method = "render(Lnet/minecraft/world/entity/projectile/FishingHook;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private void gravityApiCat$checkCamera(FishingHook hook, float entityYaw, float partialTick, PoseStack poseStack,
                                          MultiBufferSource buffer, int light, CallbackInfo ci) {
        this.gravityApiCat$cameraRolled = Minecraft.getInstance().getCameraEntity() instanceof Player p
                && ClimbLogic.renderFrame(p, partialTick) != null;
    }

    /**
     * Поворот картинки поплавка «лицом к камере».
     *
     * Зачем: ваниль поворачивает картинку как камеру, вместе с её креном. У лазающего игрока камера с креном,
     * поэтому на потолке картинка вставала по его «верху»: красный верх поплавка уходил под воду, крючок
     * торчал над водой, а леска цеплялась снизу - поплавок выглядел перевёрнутым.
     * Здесь строим поворот камеры без крена, как у обычного игрока, который смотрит в ту же сторону:
     * картинка смотрит на камеру, а её верх - по мировому верху. Остальные игроки видят ваниль.
     *
     * The "facing the camera" rotation of the bobber's picture.
     * Why: vanilla turns the picture like the camera, together with its roll. A climbing player's camera has roll, so on a
     * ceiling the picture stood along his "up": the red top of the bobber went under water, the hook stuck out above it, and
     * the line was attached from below - the bobber looked upside down. Here we build the camera rotation without roll, as
     * for an ordinary player looking the same way: the picture faces the camera, and its top is along the world's up. Other
     * players see vanilla.
     */
    @ModifyArg(method = "render(Lnet/minecraft/world/entity/projectile/FishingHook;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V"))
    private Quaternionf gravityApiCat$uprightBobber(Quaternionf cameraOrientation) {
        if (!this.gravityApiCat$cameraRolled) {
            return cameraOrientation;
        }
        Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        Vector3f look = camera.getLookVector();
        // Направление «вперёд по горизонтали» берём только из самого взгляда.
        // «Верх» камеры для этого не годится: на потолке он смотрит вниз по миру и разворачивал направление
        // на 180° - поплавок отворачивался и вставал ребром.
        // Если смотреть строго вертикально, горизонтали нет - оставляем прошлый поворот (поплавок виден сверху,
        // поворот вокруг взгляда почти не заметен, зато не дёргается).
        // The "forward along the horizontal" direction is taken only from the look itself. The camera's "up" is no good for
        // this: on a ceiling it points down the world and turned the direction by 180 degrees - the bobber turned away and
        // stood edge-on. When looking exactly vertically there is no horizontal - the previous turn is kept (the bobber is
        // seen from above, a turn around the look is hardly noticeable, but it does not twitch).
        float yaw = this.gravityApiCat$lastYaw;
        if (look.x * look.x + look.z * look.z > 1.0E-6F) {
            yaw = (float) Math.atan2(-look.x, look.z);              // как ванильный yRot, в радианах / like the vanilla yRot, in radians
            this.gravityApiCat$lastYaw = yaw;
        }
        float pitch = (float) Math.asin(Mth.clamp(-look.y, -1.0F, 1.0F)); // как ванильный xRot, в радианах / like the vanilla xRot, in radians
        // та же формула, что в Camera.setRotation, но без нашей рамки
        // the same formula as in Camera.setRotation, but without our frame
        return new Quaternionf().rotationYXZ((float) Math.PI - yaw, -pitch, 0.0F);
    }
}
