package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 31.12: поводок, который видно с любой стороны. Ваниль рисует его двумя лентами крест-накрест, но крест рассчитан на почти
 * горизонтальный поводок: у отвесного обе ленты ложатся в одну плоскость, и сбоку видно только тонкое ребро. Здесь крест всегда
 * стоит поперёк верёвки. Только для поводков, где моб или держащий его игрок повёрнут; остальные рисует ваниль.
 * A leash visible from any side. Vanilla draws it as two crossed ribbons, but the cross is made for an almost horizontal leash: on
 * a steep one both ribbons fall into one plane, and from the side only a thin edge is seen. Here the cross always stands across
 * the rope. Only for leashes where the mob or the player holding it is turned; vanilla draws the rest.
 */
public final class LeashRope {
    private LeashRope() {}

    /** Половина толщины, как в ванилле. / Half the thickness, as in vanilla. */
    private static final float HALF = 0.0125F;

    /** Рисуется ли сейчас такой поводок (только поток отрисовки). / Whether such a leash is being drawn now (render thread only). */
    public static boolean active;

    /**
     * Нужен ли поводку свой крест.
     * Whether the leash needs our cross.
     */
    public static boolean needed(Entity mob, Entity holder) {
        return VehicleGravity.up(mob) != null || VehicleGravity.up(holder) != null
                || (holder instanceof Player p && ClimbLogic.state(p).boxAxis != Direction.UP);
    }

    /**
     * Пара вершин в точке t верёвки (0 - у моба, 1 - у держащего). x, y, z - от начала до конца верёвки; second - вторая лента.
     * A pair of vertices at the point t of the rope (0 - at the mob, 1 - at the holder). x, y, z - from the start of the rope to its
     * end; second - the second ribbon.
     */
    public static void pair(VertexConsumer vc, Matrix4f pose, float x, float y, float z, float t, boolean second,
                            float r, float g, float b, int light) {
        // провисание - как в ванилле / the sag is as in vanilla
        float py = y > 0.0F ? y * t * t : y - y * (1.0F - t) * (1.0F - t);
        float slope = y > 0.0F ? 2.0F * y * t : 2.0F * y * (1.0F - t);
        float flat = (float) Math.sqrt(x * x + z * z);
        // вбок от верёвки; у строго отвесной - любое направление
        // sideways from the rope; for an exactly vertical one - any direction
        Vector3f side = flat > 1.0E-4F ? new Vector3f(z / flat, 0.0F, -x / flat) : new Vector3f(1.0F, 0.0F, 0.0F);
        Vector3f along = new Vector3f(x, slope, z);
        if (along.lengthSquared() < 1.0E-8F) {
            along.set(0.0F, 1.0F, 0.0F);
        }
        Vector3f across = along.normalize().cross(side, new Vector3f()); // поперёк и верёвки, и side / across both the rope and side
        float k = second ? -HALF : HALF;
        float ox = side.x * HALF + across.x * k, oy = side.y * HALF + across.y * k, oz = side.z * HALF + across.z * k;
        float px = x * t, pz = z * t;
        vc.addVertex(pose, px - ox, py - oy, pz - oz).setColor(r, g, b, 1.0F).setLight(light);
        vc.addVertex(pose, px + ox, py + oy, pz + oz).setColor(r, g, b, 1.0F).setLight(light);
    }
}
