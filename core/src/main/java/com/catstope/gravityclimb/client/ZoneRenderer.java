package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.network.ClimbNetwork;
import com.catstope.gravityclimb.zone.GravityZone;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Показ зон гравитации (/gravity zone show): фиолетовый контур, стрелка - куда тянет, над ней имя и сила.
 * Сквозь блоки контур виден бледнее.
 * Showing gravity zones (/gravity zone show): a purple outline, an arrow - where it pulls, the name and the strength above
 * it. Through blocks the outline is seen paler.
 */
@EventBusSubscriber(modid = GravityClimb.MODID, value = Dist.CLIENT)
public final class ZoneRenderer {
    private ZoneRenderer() {}

    private static final float R = 0.68F, G = 0.25F, B = 1.0F;

    /**
     * Линии сквозь блоки.
     * Lines through blocks.
     */
    private static final class Through extends RenderType {
        private Through() {
            super("", DefaultVertexFormat.POSITION, VertexFormat.Mode.LINES, 0, false, false, () -> {}, () -> {});
        }

        static final RenderType LINES = create("gravity_climb_zone_lines", DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES, 1536, false, false, CompositeState.builder()
                        .setShaderState(RENDERTYPE_LINES_SHADER)
                        .setLineState(DEFAULT_LINE)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setDepthTestState(NO_DEPTH_TEST)
                        .setWriteMaskState(COLOR_WRITE)
                        .setCullState(NO_CULL)
                        .createCompositeState(false));
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ClimbNetwork.clientZones = null;
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        ClimbNetwork.ZonesS2C shown = ClimbNetwork.clientZones;
        Minecraft mc = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || shown == null || !shown.shown() || mc.level == null
                || !shown.dimension().equals(mc.level.dimension().location()) || shown.zones().isEmpty()) {
            return;
        }
        PoseStack pose = event.getPoseStack();
        Vec3 cam = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (RenderType type : new RenderType[] {Through.LINES, RenderType.lines()}) {
            VertexConsumer vc = buffers.getBuffer(type);
            float alpha = type == Through.LINES ? 0.35F : 1.0F;
            for (GravityZone z : shown.zones()) {
                // чуть внутрь, чтобы линии не сливались с гранями блоков
                // slightly inwards, so that the lines do not merge with block faces
                LevelRenderer.renderLineBox(pose, vc, z.box().deflate(0.01).move(cam.reverse()), R, G, B, alpha);
                arrow(vc, pose, z, cam, alpha);
            }
            buffers.endBatch(type);
        }
        for (GravityZone z : shown.zones()) {
            label(mc.font, pose, buffers, event, z, cam);
        }
        buffers.endBatch();
    }

    private static double arrowLength(GravityZone z) {
        AABB b = z.box();
        return Math.min(3.0, Math.min(b.getXsize(), Math.min(b.getYsize(), b.getZsize())) * 0.7);
    }

    /**
     * Стрелка в середине зоны - куда тянет.
     * The arrow in the middle of the zone - where it pulls.
     */
    private static void arrow(VertexConsumer vc, PoseStack pose, GravityZone z, Vec3 cam, float alpha) {
        Vec3 d = Vec3.atLowerCornerOf(z.direction().getNormal());
        double len = arrowLength(z);
        Vec3 c = z.box().getCenter().subtract(cam);
        Vec3 from = c.subtract(d.scale(len * 0.5)), to = c.add(d.scale(len * 0.5));
        line(vc, pose, from, to, alpha);
        Vec3 side = Math.abs(d.y) > 0.5 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 other = d.cross(side);
        for (Vec3 s : new Vec3[] {side, side.reverse(), other, other.reverse()}) {
            line(vc, pose, to, to.subtract(d.scale(len * 0.25)).add(s.scale(len * 0.15)), alpha);
        }
    }

    private static void line(VertexConsumer vc, PoseStack pose, Vec3 a, Vec3 b, float alpha) {
        Vec3 n = b.subtract(a).normalize();
        PoseStack.Pose last = pose.last();
        vc.addVertex(last, (float) a.x, (float) a.y, (float) a.z).setColor(R, G, B, alpha)
                .setNormal(last, (float) n.x, (float) n.y, (float) n.z);
        vc.addVertex(last, (float) b.x, (float) b.y, (float) b.z).setColor(R, G, B, alpha)
                .setNormal(last, (float) n.x, (float) n.y, (float) n.z);
    }

    /**
     * Имя, сила и приоритет зоны, всегда лицом к камере.
     * Name, strength and priority of the zone, always facing the camera.
     */
    private static void label(Font font, PoseStack pose, MultiBufferSource buffers, RenderLevelStageEvent event, GravityZone z, Vec3 cam) {
        Vec3 at = z.box().getCenter().subtract(cam);
        if (at.lengthSqr() > 64.0 * 64.0) {
            return;
        }
        String text = net.minecraft.client.resources.language.I18n.get("message.gravity_climb_api.zone.label", z.name(),
                String.format(java.util.Locale.ROOT, "%.2f", z.strength()), z.priority());
        float size = 0.025F * (float) Math.max(1.0, at.length() / 10.0);
        pose.pushPose();
        pose.translate(at.x, at.y, at.z);
        pose.mulPose(event.getCamera().rotation());
        pose.scale(size, -size, size);
        font.drawInBatch(text, -font.width(text) * 0.5F, -4.0F, 0xFFD9A6FF, false, pose.last().pose(), buffers,
                Font.DisplayMode.SEE_THROUGH, 0x60000000, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
}
