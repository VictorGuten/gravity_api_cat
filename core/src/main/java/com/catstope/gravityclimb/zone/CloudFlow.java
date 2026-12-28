package com.catstope.gravityclimb.zone;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 25.12: облако зелья в зонах. Облако - это несколько плоских кругов (Part): главный лежит на «полу» своей гравитации, а там,
 * где он достаёт до места с другой гравитацией, часть облака «падает» по ней и растекается своим кругом на оставшийся радиус.
 * A potion cloud in zones. The cloud is several flat discs (Part): the main one lies on the "floor" of its gravity, and
 * where it reaches a place with another gravity, a part of the cloud "falls" along it and spreads as its own disc for the
 * remaining radius.
 */
public final class CloudFlow {
    private CloudFlow() {}

    /**
     * Толщина облака (как в ванилле).
     * Thickness of the cloud (as in vanilla).
     */
    private static final double THICK = 0.5;
    /**
     * Как далеко облако может упасть на свой «пол».
     * How far the cloud may fall to its "floor".
     */
    private static final double FALL = 8.0;
    /**
     * Насколько зайти за границу зоны, чтобы точка точно была по ту сторону.
     * How far to go beyond the zone border for the point to be surely on the other side.
     */
    private static final double INSIDE = 0.3;

    /**
     * Круг облака: середина, «верх» и радиус.
     * A disc of the cloud: the middle, "up" and the radius.
     */
    public record Part(Vec3 centre, Direction up, double radius) {
        /**
         * Случайная точка круга.
         * A random point of the disc.
         */
        public Vec3 point(double angle, double part) {
            double r = Math.sqrt(part) * this.radius;
            return this.centre.add(VehicleGravity.turn(this.up, new Vec3(Math.cos(angle) * r, 0.0, Math.sin(angle) * r)));
        }

        boolean touches(Entity e) {
            Vec3 d = VehicleGravity.unturn(this.up, e.position().subtract(this.centre));
            if (d.x * d.x + d.z * d.z > this.radius * this.radius) {
                return false;
            }
            AABB b = e.getBoundingBox();
            Vec3 n = GravityField.vec(this.up);
            double middle = b.getCenter().subtract(this.centre).dot(n);
            double half = (Math.abs(n.x) * b.getXsize() + Math.abs(n.y) * b.getYsize() + Math.abs(n.z) * b.getZsize()) * 0.5;
            return middle - half < THICK && middle + half > 0.0;
        }

        AABB box() {
            Vec3 a = VehicleGravity.turn(this.up, new Vec3(-this.radius, 0.0, -this.radius));
            Vec3 b = VehicleGravity.turn(this.up, new Vec3(this.radius, THICK, this.radius));
            return new AABB(this.centre.add(a), this.centre.add(b));
        }
    }

    /**
     * Части облака; пустой список - обычное облако, пусть считает ваниль.
     * Parts of the cloud; an empty list - an ordinary cloud, let vanilla handle it.
     */
    public static List<Part> parts(AreaEffectCloud cloud, double radius) {
        Level level = cloud.level();
        Collection<GravityZone> zones = GravityField.zones(level);
        Direction g = GravityField.sideways(cloud);
        if (g == null && zones.isEmpty()) {
            return List.of();
        }
        Direction up = g == null ? Direction.UP : g.getOpposite();
        GravityZone home = GravityField.at(level, cloud.getBoundingBox().getCenter());
        Vec3 c = cloud.position();
        if (g != null) {
            Vec3 floor = fall(cloud, c, up);
            if (floor != null && (home == null || upAt(level, floor, up) == up)) {
                c = floor;
            }
        }
        List<Part> parts = new ArrayList<>();
        parts.add(new Part(c, up, radius));
        if (g == null || home != null) {
            // своя гравитация облака (команда) от зон не делится
            // the cloud's own gravity (command) is not divided by zones
            for (GravityZone z : zones) {
                if (z != home && z.direction().getOpposite() != up) {
                    flow(cloud, parts, c, up, radius, nearest(z.box(), c), z.direction().getOpposite());
                }
            }
            if (home != null && up != Direction.UP) { // вытекает из зоны в обычный мир / flows out of the zone into the normal world
                for (Direction side : Direction.values()) {
                    if (side.getAxis() != up.getAxis()) {
                        Vec3 n = GravityField.vec(side);
                        AABB b = home.box();
                        double edge = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? b.max(side.getAxis()) : -b.min(side.getAxis());
                        flow(cloud, parts, c, up, radius, c.add(n.scale(edge - c.dot(n) + INSIDE)), Direction.UP);
                    }
                }
            }
        }
        return parts.size() == 1 && up == Direction.UP ? List.of() : parts;
    }

    /**
     * Облако дотекло до точки entry, где «верх» уже другой: дальше оно падает там и растекается на остаток радиуса.
     * The cloud has reached the point entry, where "up" is different: from there it falls and spreads for the rest of the
     * radius.
     */
    private static void flow(AreaEffectCloud cloud, List<Part> parts, Vec3 c, Direction up, double radius, Vec3 entry, Direction newUp) {
        Vec3 way = entry.subtract(c);
        Vec3 n = GravityField.vec(up);
        double rise = way.dot(n);
        double left = radius - way.subtract(n.scale(rise)).length();
        Level level = cloud.level();
        if (left < 0.25 || Math.abs(rise) > THICK || upAt(level, entry, newUp) != newUp || !open(cloud, c, entry, n)) {
            return;
        }
        Vec3 floor = fall(cloud, entry, newUp);
        if (floor != null && upAt(level, floor, newUp) == newUp) {
            parts.add(new Part(floor, newUp, left));
        }
    }

    /**
     * Ближайшая к c точка чуть внутри зоны.
     * The point closest to c slightly inside the zone.
     */
    private static Vec3 nearest(AABB b, Vec3 c) {
        return new Vec3(clamp(c.x, b.minX, b.maxX), clamp(c.y, b.minY, b.maxY), clamp(c.z, b.minZ, b.maxZ));
    }

    private static double clamp(double v, double min, double max) {
        double in = Math.min(INSIDE, (max - min) * 0.5);
        return Math.max(min + in, Math.min(max - in, v));
    }

    /**
     * Между точками нет стены.
     * There is no wall between the points.
     */
    private static boolean open(Entity e, Vec3 from, Vec3 to, Vec3 up) {
        Vec3 lift = up.scale(THICK * 0.5);
        return clip(e, from.add(lift), to.add(lift)).getType() == HitResult.Type.MISS;
    }

    /**
     * Упасть на «пол»; null - пола рядом нет.
     * Fall to the "floor"; null - no floor nearby.
     */
    private static Vec3 fall(Entity e, Vec3 from, Direction up) {
        Vec3 n = GravityField.vec(up);
        Vec3 start = from.add(n.scale(0.05));
        BlockHitResult hit = clip(e, start, start.subtract(n.scale(FALL)));
        return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation().add(n.scale(0.02));
    }

    private static BlockHitResult clip(Entity e, Vec3 from, Vec3 to) {
        return e.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, e));
    }

    /**
     * «Верх» в этом месте (чуть выше «пола», считая по own).
     * The "up" at this place (slightly above the "floor", counting by own).
     */
    private static Direction upAt(Level level, Vec3 point, Direction own) {
        GravityZone z = GravityField.at(level, point.add(GravityField.vec(own).scale(0.1)));
        return z == null ? Direction.UP : z.direction().getOpposite();
    }

    /**
     * Относится ли место к этой части: чужую сторону границы закрывает другая часть (если она есть).
     * Whether the place belongs to this part: the other side of the border is covered by another part (if there is one).
     */
    public static boolean owns(Level level, List<Part> parts, Part part, Vec3 point) {
        Direction here = upAt(level, point, part.up());
        return here == part.up() || (part == parts.get(0) && parts.stream().noneMatch(p -> p.up() == here));
    }

    public static boolean affects(List<Part> parts, Entity e) {
        for (Part p : parts) {
            if (p.touches(e) && owns(e.level(), parts, p, e.getBoundingBox().getCenter())) {
                return true;
            }
        }
        return false;
    }

    public static AABB box(List<Part> parts) {
        AABB all = parts.get(0).box();
        for (Part p : parts) {
            all = all.minmax(p.box());
        }
        return all;
    }
}
