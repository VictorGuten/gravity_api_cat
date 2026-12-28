package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Отладка. F3 - строки [Climb] справа. F3+B - векторы в мире (лучше в виде от 3-го лица).
 * Цвета: красный - «верх» рамки, синий - взгляд, зелёный - вправо, голубой - целевая нормаль,
 * фиолетовый - стена, на которую залезаем, белый - ввод движения; короткие линии от блоков:
 * серые - проигнорированы, жёлтые - касаемся, салатовая - выбранная поверхность;
 * оранжевая коробка - повёрнутый хитбокс (ровный относительно постройки, к которой прилип игрок).
 *
 * Debugging. F3 - the [Climb] lines on the right. F3+B - vectors in the world (best seen in third person). Colours: red -
 * the frame's "up", blue - the look, green - right, light blue - the target normal, purple - the wall being climbed onto,
 * white - movement input; short lines from blocks: grey - ignored, yellow - touching, lime - the chosen surface; the orange
 * box is the turned hitbox (straight relative to the structure the player is attached to).
 */
@EventBusSubscriber(modid = GravityClimb.MODID, value = Dist.CLIENT)
public final class ClimbDebugRenderer {
    private ClimbDebugRenderer() {}

    /**
     * Угол между двумя направлениями в градусах.
     * Angle between two directions in degrees.
     */
    private static double angleDeg(Vec3 a, Vec3 b) {
        if (a == null || b == null) {
            return 0.0;
        }
        double la = a.length(), lb = b.length();
        if (la < 1.0E-9 || lb < 1.0E-9) {
            return 0.0;
        }
        return Math.toDegrees(Math.acos(Mth.clamp(a.dot(b) / (la * lb), -1.0, 1.0)));
    }

    /**
     * Добавить строки [Climb] в экран F3.
     * Add the [Climb] lines to the F3 screen.
     */
    @SubscribeEvent
    public static void onDebugText(CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !mc.getDebugOverlay().showDebugScreen()) {
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        if (!s.isVisualActive()) {
            event.getRight().add("");
            event.getRight().add("[Climb] off  (/climb to enable)");
            return;
        }
        Vec3 n = s.surfaceNormal;
        Vec3 up = s.up();
        double angle = Math.toDegrees(Math.acos(Mth.clamp(up.dot(n), -1.0, 1.0)));
        event.getRight().add("");
        event.getRight().add(String.format("[Climb] mode %s | attached %s | jumpCd %d",
                s.enabled ? "ON" : "off", s.attached ? "YES" : "no", s.jumpCooldown));
        event.getRight().add(String.format("[Climb] normal %.2f %.2f %.2f", n.x, n.y, n.z));
        event.getRight().add(String.format("[Climb] up     %.2f %.2f %.2f  (to target %.1f deg)", up.x, up.y, up.z, angle));
        event.getRight().add(String.format("[Climb] gap %.3f | eye %.2f | lock %s | hitbox %s",
                s.debugMinGap, s.eyeOffset, s.lockedTarget == null ? "-" : "ticks " + s.lockTicks, s.boxAxis.getName()));
        event.getRight().add("[Climb] " + s.debugInfo);
        String underFeet = com.catstope.gravityclimb.climb.UnderFeet.debug(p);
        if (!underFeet.isEmpty()) {
            event.getRight().add("[Climb] " + underFeet);
        }
        if (s.carrier != null) {
            String extra = s.carrier.debugNative(p);
            event.getRight().add("[Climb] moving: " + s.carrier.getClass().getSimpleName()
                    + (s.debugCarry.isEmpty() ? "" : " | " + s.debugCarry) + (extra == null ? "" : " | " + extra));
            if (!s.debugStep.isEmpty()) {
                event.getRight().add("[Climb] " + s.debugStep);
            }
            ClimbLogic.AlignedBox ab = ClimbLogic.alignedBoxFor(p, s.carrier.owner());
            if (ab != null) {
                Vector3f upNow = s.frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
                event.getRight().add(String.format("[Climb] aligned hitbox: local axis %s | model drop %.3f (world box would be %.3f)",
                        ab.axis().getName(), ClimbLogic.surfaceDropFor(p, upNow, p.getBbWidth() * 0.5F),
                        ClimbLogic.surfaceDrop(upNow, p.getBbWidth() * 0.5F)));
            } else {
                event.getRight().add("[Climb] aligned hitbox: - (world box)");
            }
        }
        event.getRight().add("[Climb] surfaces checked: " + s.debugEntries.size() + "  (F3+B: show vectors)");
        // проверка прицела: совпадает ли луч, которым игра выбирает блок, с нашим взглядом и с камерой
        // aim check: does the ray the game uses for block picking match our view and the camera?
        Vec3 ours = ClimbLogic.viewVector(p, p.getXRot(), p.getYRot());
        if (ours == null) {
            ours = Vec3.directionFromRotation(p.getXRot(), p.getYRot()); // рамка ровная: взгляд ванильный / frame upright: the vanilla view is ours
        }
        Vec3 actual = p.getViewVector(1.0F);
        org.joml.Vector3f cam = mc.gameRenderer.getMainCamera().getLookVector();
        Vec3 camV = new Vec3(cam.x, cam.y, cam.z);
        double eyeDiff = p.getEyePosition(1.0F).distanceTo(ClimbLogic.eyePosition(p, 1.0F));
        event.getRight().add(String.format("[Climb] aim: view vs ours %.1f deg | camera vs ours %.1f deg | eye diff %.2f",
                angleDeg(actual, ours), angleDeg(camV, ours), eyeDiff));
    }

    /**
     * Нарисовать отладочные векторы после сущностей (только при включённых хитбоксах F3+B).
     * Draw the debug vectors after entities (only with F3+B hitboxes on).
     */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || !mc.getEntityRenderDispatcher().shouldRenderHitBoxes()) {
            return;
        }
        drawOthers(event, mc, p);
        ClimbState s = ClimbLogic.state(p);
        if (!s.isVisualActive()) {
            return;
        }
        PoseStack poseStack = event.getPoseStack();
        if (poseStack == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = buffers.getBuffer(RenderType.lines());
        PoseStack.Pose pose = poseStack.last();

        Vec3 centre = ClimbLogic.anchorLerp(p, pt);

        Quaternionf frame = s.renderFrame(pt, new Quaternionf());
        line(vc, pose, cam, centre, centre.add(axis(frame, 0, 1, 0).scale(1.0)), 1.0F, 0.2F, 0.2F);   // up
        Vec3 facing = facing(frame, p.getViewYRot(pt));
        Vec3 right = facing.cross(axis(frame, 0, 1, 0));
        line(vc, pose, cam, centre, centre.add(facing.scale(0.8)), 0.3F, 0.4F, 1.0F); // взгляд / facing
        line(vc, pose, cam, centre, centre.add(right.scale(0.5)), 0.2F, 0.9F, 0.2F);  // вправо / right
        line(vc, pose, cam, centre, centre.add(s.surfaceNormal.scale(1.4)), 0.0F, 1.0F, 1.0F);       // целевая нормаль / target normal
        if (s.lockedTarget != null) {
            line(vc, pose, cam, centre, centre.add(s.lockedTarget.scale(1.2)), 1.0F, 0.0F, 1.0F);
        }
        if (s.debugIntent != null) {
            line(vc, pose, cam, centre, centre.add(s.debugIntent.scale(0.9)), 1.0F, 1.0F, 1.0F);
        }

        for (ClimbState.DebugEntry e : s.debugEntries) {
            float r, g, b;
            switch (e.kind()) {
                case 2 -> { r = 0.4F; g = 1.0F; b = 0.0F; }
                case 3 -> { r = 1.0F; g = 0.0F; b = 1.0F; }
                case 1 -> { r = 1.0F; g = 0.9F; b = 0.0F; }
                default -> { r = 0.5F; g = 0.5F; b = 0.5F; }
            }
            Vec3 pt0 = e.point();
            line(vc, pose, cam, pt0, pt0.add(e.normal().scale(e.kind() == 2 ? 0.5 : 0.3)), r, g, b);
            double c = 0.04;
            line(vc, pose, cam, pt0.add(-c, 0, 0), pt0.add(c, 0, 0), r, g, b);
            line(vc, pose, cam, pt0.add(0, -c, 0), pt0.add(0, c, 0), r, g, b);
            line(vc, pose, cam, pt0.add(0, 0, -c), pt0.add(0, 0, c), r, g, b);
        }
        // повёрнутый хитбокс (оранжевый): коробка, ровная относительно постройки, к которой прилип игрок.
        // 21.12: от первого лица свой не рисуем - он вокруг камеры и только мешает
        // the turned hitbox (orange): a box straight relative to the structure the player is attached to. In first person
        // our own is not drawn - it surrounds the camera and only gets in the way
        boolean firstPerson = mc.options.getCameraType().isFirstPerson() && mc.getCameraEntity() == p;
        ClimbLogic.AlignedBox ab = firstPerson ? null : ClimbLogic.realBox(p);
        if (ab != null) {
            // сдвиг между тиками, чтобы не дрожала
            // shift between ticks, so that it does not tremble
            orangeBox(vc, pose, cam, ab, centre.subtract(ClimbLogic.anchor(p)), 1.0F);
        }
        buffers.endBatch(RenderType.lines());
    }

    /**
     * 21.12: повёрнутые хитбоксы других игроков - по ним и проходит урон (ClimbLogic.realBox).
     * Turned hitboxes of other players - damage goes by them too (ClimbLogic.realBox).
     */
    private static void drawOthers(RenderLevelStageEvent event, Minecraft mc, LocalPlayer self) {
        PoseStack poseStack = event.getPoseStack();
        if (poseStack == null || mc.level == null) {
            return;
        }
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer vc = null;
        for (net.minecraft.world.entity.player.Player other : mc.level.players()) {
            if (other == self || other.isInvisible() || other.distanceToSqr(cam) > 96.0 * 96.0) {
                continue;
            }
            ClimbLogic.AlignedBox box = ClimbLogic.realBox(other);
            if (box == null) {
                continue;
            }
            if (vc == null) {
                vc = buffers.getBuffer(RenderType.lines());
            }
            orangeBox(vc, poseStack.last(), cam, box, Vec3.ZERO, pt);
        }
        if (vc != null) {
            buffers.endBatch(RenderType.lines());
        }
    }

    /**
     * Нарисовать повёрнутый хитбокс: углы - по позе постройки на долю тика pt, плюс сдвиг shift.
     * Draw a turned hitbox: corners by the structure's pose at the tick fraction pt, plus the offset shift.
     */
    private static void orangeBox(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, ClimbLogic.AlignedBox box, Vec3 shift, float pt) {
        AABB b = box.local();
        Vec3[] c = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            Vec3 corner = new Vec3((i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ);
            Vec3 at = pt < 1.0F ? box.surface().toWorldAt(corner, pt) : null;
            c[i] = (at == null ? box.surface().toWorld(corner) : at).add(shift);
        }
        int[][] edges = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};
        for (int[] e : edges) {
            line(vc, pose, cam, c[e[0]], c[e[1]], 1.0F, 0.55F, 0.0F);
        }
    }

    /**
     * Ось рамки в мире.
     * An axis of the frame in the world.
     */
    private static Vec3 axis(Quaternionf frame, float x, float y, float z) {
        Vector3f v = frame.transform(new Vector3f(x, y, z));
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Направление взгляда по горизонтали рамки.
     * The look direction along the frame's horizontal.
     */
    private static Vec3 facing(Quaternionf frame, float yawDeg) {
        float yaw = yawDeg * Mth.DEG_TO_RAD;
        return axis(frame, -Mth.sin(yaw), 0.0F, Mth.cos(yaw));
    }

    /**
     * Нарисовать один отрезок.
     * Draw one line segment.
     */
    private static void line(VertexConsumer vc, PoseStack.Pose pose, Vec3 cam, Vec3 a, Vec3 b, float r, float g, float bl) {
        Vec3 d = b.subtract(a);
        double len = d.length();
        if (len < 1.0E-6) {
            return;
        }
        float nx = (float) (d.x / len), ny = (float) (d.y / len), nz = (float) (d.z / len);
        vc.addVertex(pose, (float) (a.x - cam.x), (float) (a.y - cam.y), (float) (a.z - cam.z))
                .setColor(r, g, bl, 1.0F).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, (float) (b.x - cam.x), (float) (b.y - cam.y), (float) (b.z - cam.z))
                .setColor(r, g, bl, 1.0F).setNormal(pose, nx, ny, nz);
    }
}
