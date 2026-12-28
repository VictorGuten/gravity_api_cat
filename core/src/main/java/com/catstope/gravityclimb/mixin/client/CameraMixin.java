package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Unique;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Камера = рамка (плавно, slerp каждый кадр) x ванильные yaw/pitch.
 * Отрисовка мира берёт поворот из Camera.rotation(), поэтому крен работает сам собой,
 * а вид от 3-го лица и спереди отодвигаются по повёрнутым осям.
 * Camera = frame (smooth, slerp every frame) x vanilla yaw/pitch. World drawing takes the rotation from Camera.rotation(),
 * so the roll works by itself, and the third-person and front views move back along the turned axes.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private Entity entity;
    @Shadow private float partialTickTime;
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow @Final private static Vector3f FORWARDS;
    @Shadow @Final private static Vector3f UP;
    @Shadow @Final private static Vector3f LEFT;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    /**
     * После ванильного setRotation домножить поворот камеры на рамку и пересчитать её оси.
     * After vanilla setRotation multiply the camera rotation by the frame and recompute its axes.
     */
    @Inject(method = "setRotation(FFF)V", at = @At("TAIL"))
    private void gravityApiCat$applyFrame(float yRot, float xRot, float roll, CallbackInfo ci) {
        if (this.entity instanceof Player p && !p.isSleeping()) {
            Quaternionf frame = ClimbLogic.renderFrame(p, this.partialTickTime);
            if (frame != null) {
                this.rotation.premul(frame);
                FORWARDS.rotate(this.rotation, this.forwards);
                UP.rotate(this.rotation, this.up);
                LEFT.rotate(this.rotation, this.left);
            }
        }
    }

    /**
     * После ванильной установки позиции камеры - поставить её в настоящие глаза.
     * After vanilla sets the camera position - put it at the real eyes.
     */
    @Inject(method = "setup",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void gravityApiCat$eyePosition(BlockGetter level, Entity entity, boolean detached, boolean mirrored, float partialTick,
                                           CallbackInfo ci) {
        if (entity instanceof Player p && !p.isSleeping()) {
            Vec3 eye = ClimbLogic.eyePosition(p, partialTick);
            if (eye != null) {
                if (!detached && ClimbLogic.renderFrame(p, partialTick) != null) {
                    // только для картинки, логика глаз та же
                    // only for the picture, the logic of the eyes is the same
                    eye = gravityApiCat$keepOffBlocks(p, eye);
                }
                this.setPosition(eye);
            }
        }
    }

    /**
     * Насколько камера держится от блоков (ближняя плоскость отрисовки ~0.05 блока).
     * How far the camera keeps from blocks (the near drawing plane is ~0.05 of a block).
     */
    @Unique
    private static final double GRAVITY_API_CAT$CAMERA_GAP = 0.08;

    /**
     * Отодвинуть камеру (1-е лицо, лазающий игрок) от ближайших блоков, если она к ним ближе CAMERA_GAP.
     * Зачем: у маленьких моделей во внутреннем углу глаза почти вплотную к двум стенам, а мир рисуется
     * начиная с ~0.05 блока от камеры - ближняя стена срезалась, и было видно блок изнутри.
     * Отталкиваемся от ближайших точек коробок коллизий (несколько проходов - для угла из нескольких стен).
     * Move the camera (first person, climbing player) away from the nearest blocks if it is closer to them than CAMERA_GAP.
     * Why: for small models in an inner corner the eyes are almost right at two walls, and the world is drawn starting ~0.05
     * of a block from the camera - the near wall was cut off and the inside of the block was seen. We push away from the
     * nearest points of collision boxes (several passes - for a corner of several walls).
     */
    @Unique
    private static Vec3 gravityApiCat$keepOffBlocks(Player p, Vec3 cam) {
        double gap = GRAVITY_API_CAT$CAMERA_GAP;
        for (int pass = 0; pass < 3; pass++) {
            AABB area = new AABB(cam.x - gap, cam.y - gap, cam.z - gap, cam.x + gap, cam.y + gap, cam.z + gap);
            Vec3 push = Vec3.ZERO;
            for (VoxelShape shape : p.level().getBlockCollisions(null, area)) {
                for (AABB box : shape.toAabbs()) {
                    double cx = Mth.clamp(cam.x, box.minX, box.maxX);
                    double cy = Mth.clamp(cam.y, box.minY, box.maxY);
                    double cz = Mth.clamp(cam.z, box.minZ, box.maxZ);
                    Vec3 away = new Vec3(cam.x - cx, cam.y - cy, cam.z - cz);
                    double d = away.length();
                    if (d > 1.0E-6 && d < gap) {
                        push = push.add(away.scale((gap - d) / d));
                    }
                }
            }
            if (push.lengthSqr() < 1.0E-10) {
                break;
            }
            cam = cam.add(push);
        }
        return cam;
    }
}
