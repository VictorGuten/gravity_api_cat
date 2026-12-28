package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.client.GuiEntityRender;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelBakery;
import org.joml.Quaternionf;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * F3+B для лазающего игрока: ваниль рисует «глаза» на высоте ног+глаза по вертикали мира на всю
 * ширину хитбокса. Рисуем хитбокс, кубик в настоящих глазах и настоящий взгляд.
 * Ещё (20.12): огонь на горящем игроке - вдоль его тела, а пламя всегда вверх по миру.
 * F3+B for a climbing player: vanilla draws the "eyes" at the feet+eyes height along the world's vertical over the whole
 * hitbox width. We draw the hitbox, a small cube at the real eyes and the real look. Also: fire on a burning player goes
 * along his body, and the flames always go up the world.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    /**
     * 25.12: тень игра умеет рисовать только вниз - у предмета и т.п. со своим «полом» сбоку её не рисуем.
     * The game can draw a shadow only downwards - for an item and the like with a sideways "floor" it is not drawn.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
            method = "render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;getShadowRadius(Lnet/minecraft/world/entity/Entity;)F"))
    private float gravityClimb$noSideShadow(float radius, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) Entity entity) {
        return com.catstope.gravityclimb.zone.GravityField.sideways(entity) == null ? radius : 0.0F;
    }

    /**
     * Заменить ванильную отрисовку хитбокса F3+B для лазающего игрока (в инвентаре - ванильная).
     * Replace the vanilla F3+B hitbox drawing for a climbing player (vanilla in the inventory).
     */
    @Inject(method = "renderHitbox", at = @At("HEAD"), cancellable = true)
    private static void gravityApiCat$hitbox(PoseStack poseStack, VertexConsumer vc, Entity entity, float partialTick,
                                             float r, float g, float b, CallbackInfo ci) {
        if (!(entity instanceof Player p) || !ClimbLogic.state(p).isVisualActive() || GuiEntityRender.active()) {
            return;
        }
        Vec3 origin = p.position();
        AABB box = p.getBoundingBox().move(-origin.x, -origin.y, -origin.z);
        if (ClimbLogic.realBox(p) != null) {
            // 21.12: на штуке Create работает повёрнутый хитбокс (оранжевый), ровный - тусклый: урон по нему не идёт
            // on a Create contraption the turned hitbox (orange) works, the straight one is dim: damage does not go by it
            LevelRenderer.renderLineBox(poseStack, vc, box, 0.5F, 0.5F, 0.5F, 0.3F);
        } else {
            LevelRenderer.renderLineBox(poseStack, vc, box, r, g, b, 1.0F);
        }

        Vec3 eye = p.getEyePosition().subtract(origin);
        double s = Math.min(0.1, p.getBbWidth() * 0.15); // метка глаз; для маленьких игроков уменьшена / eye marker, scaled for tiny players
        LevelRenderer.renderLineBox(poseStack, vc, eye.x - s, eye.y - s, eye.z - s, eye.x + s, eye.y + s, eye.z + s,
                1.0F, 0.0F, 0.0F, 1.0F);

        Vec3 view = p.getViewVector(partialTick).scale(2.0);
        PoseStack.Pose pose = poseStack.last();
        Vec3 n = view.normalize();
        vc.addVertex(pose, (float) eye.x, (float) eye.y, (float) eye.z)
                .setColor(0.0F, 0.0F, 1.0F, 1.0F).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
        vc.addVertex(pose, (float) (eye.x + view.x), (float) (eye.y + view.y), (float) (eye.z + view.z))
                .setColor(0.0F, 0.0F, 1.0F, 1.0F).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
        ci.cancel();
    }

    /**
     * 20.12: огонь на горящем повёрнутом игроке. Ваниль ставит один столб пламени высотой с рост игрока над точкой ног,
     * не зная, что игрок лежит на стене. Свой вариант: пламя всегда вверх по миру (как у настоящего огня), но по форме
     * хитбокса в мире. Стоит или висит вниз головой (коробка вытянута вверх) - один столб на всю коробку.
     * Лежит (коробка вытянута вбок) - коробку режем вдоль на кубики (ноги, тело с головой) и над каждым - свой столб.
     * Fire on a burning turned player. Vanilla puts one column of flame as tall as the player above the feet point, not
     * knowing that the player lies on a wall. Our version: the flames always go up the world (like real fire), but follow
     * the shape of the hitbox in the world. Standing or hanging upside down (the box is stretched up) - one column for the
     * whole box. Lying (the box is stretched sideways) - the box is cut lengthwise into cubes (legs, body with head) and
     * each gets its own column.
     */
    @Inject(method = "renderFlame", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$flame(PoseStack poseStack, MultiBufferSource buffer, Entity entity, Quaternionf cameraY,
                                    CallbackInfo ci) {
        // 25.12: и на мобах, повёрнутых гравитацией
        // on mobs turned by gravity too
        boolean turned = entity instanceof Player p ? ClimbLogic.state(p).isVisualActive()
                : com.catstope.gravityclimb.zone.VehicleGravity.up(entity) != null;
        if (!turned || GuiEntityRender.active()) {
            return;
        }
        if (com.catstope.gravityclimb.Settings.fireWithBody() && gravityClimb$bodyFlame(poseStack, buffer, entity, cameraY)) {
            ci.cancel();
            return;
        }
        Vec3 origin = entity.position();
        AABB box = entity.getBoundingBox().move(-origin.x, -origin.y, -origin.z);
        double sx = box.getXsize(), sy = box.getYsize(), sz = box.getZsize();
        VertexConsumer vc = buffer.getBuffer(Sheets.cutoutBlockSheet());
        double longSide = Math.max(sx, sz);
        if (sy >= longSide * 0.99) {
            // стоит или вниз головой: один столб на всю коробку
            // standing or upside down: one column for the whole box
            flameColumn(poseStack, vc, cameraY, (box.minX + box.maxX) * 0.5, box.minY, (box.minZ + box.maxZ) * 0.5,
                    (float) (longSide * 1.4), (float) sy);
        } else {
            // лежит: кубики вдоль длинной стороны
            // lying: cubes along the long side
            double shortSide = Math.min(sx, sz);
            int n = Math.max(1, (int) Math.round(longSide / Math.max(shortSide, 1.0E-3)));
            double seg = longSide / n;
            float height = (float) (Math.max(sy, seg) * 1.3);
            for (int k = 0; k < n; k++) {
                double c = -longSide * 0.5 + seg * (k + 0.5);
                double x = (box.minX + box.maxX) * 0.5 + (sx >= sz ? c : 0.0);
                double z = (box.minZ + box.maxZ) * 0.5 + (sx >= sz ? 0.0 : c);
                flameColumn(poseStack, vc, cameraY, x, box.minY, z, (float) (Math.max(seg, shortSide) * 1.4), height);
            }
        }
        ci.cancel();
    }

    /**
     * 25.12: огонь при изменённой гравитации - вместе с телом (Settings.gravityFire): обычный столб от ног к голове, повёрнутый
     * так же, как модель. false - здесь не гравитация, а прилипание (/climb): там пламя вверх по миру.
     * Fire with changed gravity - together with the body (Settings.gravityFire): an ordinary column from feet to head,
     * turned the same way as the model. false - this is not gravity but climbing (/climb): there the flames go up the world.
     */
    @org.spongepowered.asm.mixin.Unique
    private static boolean gravityClimb$bodyFlame(PoseStack poseStack, MultiBufferSource buffer, Entity entity, Quaternionf cameraY) {
        poseStack.pushPose();
        if (entity instanceof Player p) {
            com.catstope.gravityclimb.climb.ClimbState s = ClimbLogic.state(p);
            if (s.enabled) {
                poseStack.popPose();
                return false;
            }
            float half = p.getBbWidth() * 0.5F;
            poseStack.translate(s.boxAxis.getStepX() * half, s.boxAxis.getStepY() * half, s.boxAxis.getStepZ() * half);
            // поворот модели в этом кадре: огонь рисуется сразу после неё
            // the model's turn in this frame: fire is drawn right after it
            poseStack.mulPose(s.renderFrameCache);
            poseStack.translate(0.0F, -half, 0.0F);
        } else {
            com.catstope.gravityclimb.client.VehicleTurn.apply(entity,
                    net.minecraft.client.Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false), poseStack);
        }
        flameColumn(poseStack, buffer.getBuffer(Sheets.cutoutBlockSheet()), cameraY, 0.0, 0.0, 0.0,
                entity.getBbWidth() * 1.4F, entity.getBbHeight());
        poseStack.popPose();
        return true;
    }

    /**
     * Один столб пламени: основание в точке (x, y, z), повёрнут к камере вокруг вертикали мира. Слои огня (два кадра
     * текстуры по очереди) идут снизу вверх, каждый чуть уже и чуть ближе к камере, пока не наберётся высота height.
     * 20.12 (2): поворот к камере считаем сами - по направлению от столба к камере в плоскости мира. Ванильный
     * (cameraY) берётся из поворота камеры, а она у нас наклонена вместе с игроком: пламя разворачивалось к камере
     * обратной стороной и пропадало. И каждый слой рисуем с двух сторон - видно под любым углом.
     *
     * One column of flame: the base is at the point (x, y, z), turned to the camera around the world's vertical. Layers of
     * fire (two texture frames in turn) go from bottom to top, each slightly narrower and slightly closer to the camera,
     * until the height is reached. We compute the turn to the camera ourselves - by the direction from the column to the
     * camera in the world's plane. The vanilla one (cameraY) is taken from the camera rotation, and ours is tilted together
     * with the player: the flame turned its back side to the camera and disappeared. And every layer is drawn on two sides -
     * visible from any angle.
     */
    private static void flameColumn(PoseStack poseStack, VertexConsumer vc, Quaternionf cameraY, double x, double y,
                                    double z, float width, float height) {
        TextureAtlasSprite a = ModelBakery.FIRE_0.sprite();
        TextureAtlasSprite b = ModelBakery.FIRE_1.sprite();
        poseStack.pushPose();
        poseStack.translate(x, y, z);
        // камера - в начале координат стека матриц (поворот камеры игра держит отдельно); где она относительно столба,
        // даёт обратная матрица - верно и для столба, повёрнутого вместе с телом
        // the camera is at the origin of the matrix stack (the game keeps the camera rotation separately); where it is
        // relative to the column is given by the inverse matrix - right for a column turned together with the body too
        org.joml.Vector3f cam = new org.joml.Matrix4f(poseStack.last().pose()).invert().transformPosition(new org.joml.Vector3f());
        double dx = cam.x, dz = cam.z;
        if (dx * dx + dz * dz > 1.0E-8) {
            poseStack.mulPose(new Quaternionf().rotationY((float) Math.atan2(dx, dz)));
        } else {
            poseStack.mulPose(cameraY); // камера ровно над/под столбом / the camera is exactly above or below the column
        }
        PoseStack.Pose pose = poseStack.last();
        float half = width * 0.5F;
        float bottom = 0.0F;
        float depth = width * 0.2F;
        float layer = width;
        for (int i = 0; bottom < height && i < 16; i++) {
            TextureAtlasSprite s = (i & 1) == 0 ? a : b;
            float u0 = s.getU0(), u1 = s.getU1();
            if (((i >> 1) & 1) == 1) {
                float t = u0;
                u0 = u1;
                u1 = t;
            }
            float top = bottom + layer;
            // лицевая сторона (против часовой, если смотреть от камеры) и обратная - тот же квадрат в другом порядке
            // the front side (counter-clockwise when seen from the camera) and the back - the same square in another order
            flameVertex(vc, pose, -half, bottom, depth, u0, s.getV1());
            flameVertex(vc, pose, half, bottom, depth, u1, s.getV1());
            flameVertex(vc, pose, half, top, depth, u1, s.getV0());
            flameVertex(vc, pose, -half, top, depth, u0, s.getV0());
            flameVertex(vc, pose, half, bottom, depth, u1, s.getV1());
            flameVertex(vc, pose, -half, bottom, depth, u0, s.getV1());
            flameVertex(vc, pose, -half, top, depth, u0, s.getV0());
            flameVertex(vc, pose, half, top, depth, u1, s.getV0());
            bottom += layer * 0.45F;
            half *= 0.9F;
            depth += 0.03F;
        }
        poseStack.popPose();
    }

    private static void flameVertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float v) {
        vc.addVertex(pose, x, y, z).setColor(-1).setUv(u, v).setUv1(0, 10).setLight(240).setNormal(pose, 0.0F, 1.0F, 0.0F);
    }
}
