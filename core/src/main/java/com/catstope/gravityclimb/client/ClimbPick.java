package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.MovingSurface;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Свой поиск блока под крестовиной для игрока на стене или потолке.
 * Луч - из наших «настоящих глаз» по нашему взгляду (то же, что видит камера). Ищем блок мира и блоки ближайших
 * кораблей: для корабля луч переводится в координаты его участка (там его блоки стоят ровно) и ищется там.
 * Найденный блок корабля остаётся в координатах участка - так же, как его отдаёт сам Sable.
 * В обычной позе ничего не меняем: там всё работает как без нашего мода.
 *
 * Our own search for the block under the crosshair for a player on a wall or ceiling. The ray goes from our "real eyes"
 * along our look (the same that the camera sees). We look for a world block and for blocks of the nearest ships: for a ship
 * the ray is converted to the coordinates of its plot (its blocks stand straight there) and searched there. The ship block
 * found stays in plot coordinates - the same way Sable itself returns it. In the normal pose nothing is changed: everything
 * works there as without our mod.
 */
public final class ClimbPick {
    private ClimbPick() {}

    /**
     * Пересчитать minecraft.hitResult, если игрок висит на стене/потолке.
     * Recompute minecraft.hitResult if the player hangs on a wall or ceiling.
     */
    public static void repick(Minecraft mc, float partialTicks) {
        if (!(mc.getCameraEntity() instanceof LocalPlayer p) || mc.level == null) {
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        if (!s.active() || ClimbState.isIdentity(s.frame)) {
            return; // стоит ровно: ванильный выбор (или выбор других модов) верен / upright: the vanilla / other mods' picking is right
        }
        if (mc.hitResult instanceof EntityHitResult) {
            return; // под крестовиной сущность: её и оставляем / an entity under the crosshair: keep it
        }
        double range = p.blockInteractionRange();
        Vec3 eye = p.getEyePosition(partialTicks);
        Vec3 dir = p.getViewVector(partialTicks);
        Vec3 end = eye.add(dir.scale(range));

        HitResult best = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        double bestDist = best.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : best.getLocation().distanceTo(eye);

        if (MovingSurfaces.any()) {
            AABB area = new AABB(eye, end).inflate(1.0);
            HitResult[] found = {best};
            double[] dist = {bestDist};
            MovingSurfaces.find(p, area, surface -> {
                if (!surface.pickableInLocal()) {
                    return;
                }
                // 26.12: глаза взяты на момент кадра, значит и корабль - по позе, по которой он нарисован в этом кадре.
                // Раньше брали позу конца тика: на быстром корабле обводка блока прыгала, у края блока выбирался соседний.
                // the eyes are taken at the moment of the frame, so the ship too - by the pose it is drawn by in this frame.
                // Before, the pose of the tick's end was used: on a fast ship the block outline jumped, and near a block's edge
                // the neighbouring one was picked.
                Vec3 drawnFrom = surface.toLocalAt(eye, partialTicks);
                Vec3 drawnTo = surface.toLocalAt(end, partialTicks);
                boolean drawn = drawnFrom != null && drawnTo != null;
                Vec3 from = drawn ? drawnFrom : surface.toLocal(eye);
                Vec3 to = drawn ? drawnTo : surface.toLocal(end);
                BlockHitResult r = mc.level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
                if (r.getType() != HitResult.Type.BLOCK) {
                    return;
                }
                Vec3 hit = drawn ? surface.toWorldAt(r.getLocation(), partialTicks) : surface.toWorld(r.getLocation());
                double d = hit.distanceTo(eye);
                if (d < dist[0]) {
                    dist[0] = d;
                    found[0] = r;
                }
            });
            best = found[0];
        }
        mc.hitResult = best;
    }
}
