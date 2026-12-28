package com.catstope.gravityclimb.climb;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;

/**
 * Реестр источников движущихся поверхностей. Модули совместимости (Create, позже Sable) добавляют сюда
 * свой поиск, только если соответствующий мод установлен, поэтому без этих модов их классы не грузятся.
 * Registry of the sources of moving surfaces. Compatibility modules (Create, Sable) add their search here only if the
 * corresponding mod is installed, so without these mods their classes are not loaded.
 */
public final class MovingSurfaces {
    private MovingSurfaces() {}

    /**
     * Источник: «передай в out все движущиеся поверхности рядом с областью area (мировые координаты)».
     * A source: "pass to out all moving surfaces near the area area (world coordinates)".
     */
    public interface Provider {
        void find(Player player, AABB area, Consumer<MovingSurface> out);
    }

    private static final List<Provider> PROVIDERS = new ArrayList<>();

    /**
     * Поиск структуры по её сетевому номеру (MovingSurface.netKey) в мире клиента. null - не нашлась.
     * Search for a structure by its network id (MovingSurface.netKey) in the client's world. null - not found.
     */
    public interface Resolver {
        MovingSurface resolve(net.minecraft.world.level.Level level, MovingSurface.NetKey key);
    }

    private static final List<Resolver> RESOLVERS = new ArrayList<>();

    /**
     * Добавить поиск по сетевому номеру (вызывается при загрузке мода).
     * Add a search by network id (called while the mod is loading).
     */
    public static void registerResolver(Resolver resolver) {
        RESOLVERS.add(resolver);
    }

    /**
     * Найти структуру по сетевому номеру.
     * Find a structure by its network id.
     */
    public static MovingSurface resolve(net.minecraft.world.level.Level level, MovingSurface.NetKey key) {
        if (key == null) {
            return null;
        }
        for (Resolver r : RESOLVERS) {
            MovingSurface s = r.resolve(level, key);
            if (s != null && s.isValid()) {
                return s;
            }
        }
        return null;
    }

    /**
     * Добавить источник (вызывается при загрузке мода).
     * Add a source (called while the mod is loading).
     */
    public static void register(Provider provider) {
        PROVIDERS.add(provider);
    }

    /**
     * Есть ли хоть один источник (без модов совместимости - нет, и логика лазания работает как раньше).
     * Whether there is at least one source (without compatibility mods there is none, and the climbing logic works on
     * ordinary blocks only).
     */
    public static boolean any() {
        return !PROVIDERS.isEmpty();
    }

    /**
     * Все движущиеся поверхности рядом с областью.
     * All moving surfaces near the area.
     */
    public static void find(Player player, AABB area, Consumer<MovingSurface> out) {
        for (Provider p : PROVIDERS) {
            p.find(player, area, out);
        }
    }

    /**
     * 20.12 (шаг 2): поверхности рядом с областью, которые заменяют блоки мира (MovingSurface.replacesWorldBlocks).
     * Пустой список - таких нет (обычно).
     * Surfaces near the area that replace world blocks (MovingSurface.replacesWorldBlocks). An empty list - none (the usual
     * case).
     */
    public static List<MovingSurface> replacing(Player player, AABB area) {
        List<MovingSurface> list = new ArrayList<>(1);
        if (!any()) {
            return list;
        }
        find(player, area, s -> {
            // 26.12: плиты на кораблях заменяют блоки корабля, а не мира / slabs on ships replace the ship's blocks, not the world's
            if (s.replacesWorldBlocks() && s.host() == null && s.isValid() && !list.contains(s)) {
                list.add(s);
            }
        });
        return list;
    }

    /**
     * 21.12 (стык): какой блок мира на самом деле под игроком: обычный - он сам; заменённый поверхностью (наклонная
     * лента) - сосед, продолжением которого он стал на стыке, или null (нет такого).
     * Joint: which world block is really under the player: an ordinary one - itself; one replaced by a surface (a sloped
     * belt) - the neighbour whose continuation it has become at the joint, or null (none).
     */
    public static net.minecraft.core.BlockPos realBlock(Player player, net.minecraft.core.BlockPos pos) {
        for (MovingSurface s : replacing(player, new AABB(pos).deflate(0.01))) {
            if (s.replacesWorldBlock(pos)) {
                return s.jointNeighbour(pos);
            }
        }
        return pos;
    }

    /**
     * 21.12 (стык): движение игрока, который держится за блоки МИРА, обрезать о наклонную плиту у её стыка (её
     * ступеньки ванильное движение там не видит, см. ClimbLogic.filterColliders). Упёрся - скользит вдоль плиты.
     * Если коробка уже в плите (только что сошёл с неё, повёрнутый хитбокс сменился ровным) - глубже не пускаем,
     * наружу можно.
     * Joint: clip the movement of a player holding on to WORLD blocks against a sloped slab at its joint (vanilla movement
     * does not see its steps there, see ClimbLogic.filterColliders). Ran into it - slides along the slab. If the box is
     * already in the slab (just stepped off it, the turned hitbox was replaced by the straight one) - it is not let deeper,
     * but may go out.
     */
    public static Vec3 clipJoint(Player player, AABB box, Vec3 v) {
        if (v.lengthSqr() < 1.0E-12) {
            return v;
        }
        List<MovingSurface> list = replacing(player, box.expandTowards(v).inflate(0.1));
        Vec3 foot = ClimbLogic.anchor(player);
        // стоим над торцом плиты, спрятанным под соседом: он не твёрдый (иначе прижатие соскальзывало бы по нему вбок)
        // we stand above the end of the slab hidden under a neighbour: it is not solid (otherwise pressing would slide
        // sideways along it)
        list.removeIf(s -> !s.nearJoint(foot) || facingHidden(s, foot));
        if (list.isEmpty()) {
            return v;
        }
        double limit = Math.max(jointDepth(list, box), 1.0E-3) + 1.0E-6;
        if (jointDepth(list, box.move(v)) <= limit) {
            return v;
        }
        double lo = 0.0, hi = 1.0;
        for (int i = 0; i < 8; i++) {
            double mid = (lo + hi) * 0.5;
            if (jointDepth(list, box.move(v.scale(mid))) <= limit) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        Vec3 done = v.scale(lo), rest = v.scale(1.0 - lo);
        for (MovingSurface s : list) {
            Vec3 c = s.toLocal(foot);
            Vec3[] n = {null};
            s.collectLocalBoxes(new AABB(c, c).inflate(3.0), bb -> {
                Vec3 q = new Vec3(net.minecraft.util.Mth.clamp(c.x, bb.minX, bb.maxX),
                        net.minecraft.util.Mth.clamp(c.y, bb.minY, bb.maxY), net.minecraft.util.Mth.clamp(c.z, bb.minZ, bb.maxZ));
                Vec3 d = c.subtract(q);
                if (d.lengthSqr() > 1.0E-10) {
                    n[0] = s.dirToWorld(d.normalize());
                }
            });
            if (n[0] != null && rest.dot(n[0]) < 0.0) {
                rest = rest.subtract(n[0].scale(rest.dot(n[0])));
            }
        }
        Vec3 slid = done.add(rest);
        if (jointDepth(list, box.move(slid)) <= limit) {
            return slid;
        }
        // на верхнем ребре стыка вдоль плиты тоже не пройти (коробка лежит на ребре): как ваниль, пробуем без одной из
        // осей мира и берём самый длинный шаг. Без этого игрок замирал на ребре на несколько секунд.
        // on the upper edge of the joint it is impossible to go along the slab either (the box lies on the edge): like
        // vanilla, try without one of the world axes and take the longest step. Without this the player froze on the edge
        // for several seconds.
        Vec3 left = v.scale(1.0 - lo), best = done;
        double bestLen = 0.0;
        for (Vec3 cut : new Vec3[] {new Vec3(left.x, 0, left.z), new Vec3(0, left.y, left.z), new Vec3(left.x, left.y, 0)}) {
            if (cut.lengthSqr() > bestLen && jointDepth(list, box.move(done.add(cut))) <= limit) {
                bestLen = cut.lengthSqr();
                best = done.add(cut);
            }
        }
        return best;
    }

    /**
     * 21.12 (6): коробка box (ровная по миру) касается наклонной ленты у её стыка - для защиты Shift это опора.
     * The box box (straight in the world) touches a sloped belt at its joint - for the sneaking protection this is support.
     */
    public static boolean touchesJoint(Player player, AABB box) {
        List<MovingSurface> list = replacing(player, box.inflate(0.1));
        list.removeIf(s -> !s.nearJoint(box.getCenter()));
        return !list.isEmpty() && jointDepth(list, box) > 0.0;
    }

    /**
     * Ближайшая к точке грань плиты - торец, спрятанный под соседом (MovingSurface.hiddenFace)?
     * Is the slab's face closest to the point an end hidden under a neighbour (MovingSurface.hiddenFace)?
     */
    private static boolean facingHidden(MovingSurface s, Vec3 world) {
        Vec3 c = s.toLocal(world);
        boolean[] hidden = {false};
        s.collectLocalBoxes(new AABB(c, c).inflate(3.0), bb -> {
            Vec3 d = c.subtract(new Vec3(net.minecraft.util.Mth.clamp(c.x, bb.minX, bb.maxX),
                    net.minecraft.util.Mth.clamp(c.y, bb.minY, bb.maxY), net.minecraft.util.Mth.clamp(c.z, bb.minZ, bb.maxZ)));
            if (d.lengthSqr() > 1.0E-10 && s.hiddenFace(d.normalize())) {
                hidden[0] = true;
            }
        });
        return hidden[0];
    }

    /**
     * Насколько ровная по миру коробка box залезла в плиты list (наибольшая глубина).
     * How deep the world-straight box box got into the slabs of list (the greatest depth).
     */
    private static double jointDepth(List<MovingSurface> list, AABB box) {
        double[] half = {box.getXsize() * 0.5, box.getYsize() * 0.5, box.getZsize() * 0.5};
        double r = Math.sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2]);
        double[] max = {0.0};
        for (MovingSurface s : list) {
            Vec3 c = s.toLocal(box.getCenter());
            Vec3[] axes = {s.dirToLocal(new Vec3(1, 0, 0)), s.dirToLocal(new Vec3(0, 1, 0)), s.dirToLocal(new Vec3(0, 0, 1))};
            s.collectLocalBoxes(new AABB(c, c).inflate(r), bb -> max[0] = Math.max(max[0], ClimbLogic.obbPenetration(c, axes, half, bb)));
        }
        return max[0];
    }

    /**
     * 20.12 (шаг 2): коробки коллизий блоков МИРА (в мировых координатах) у области area - как
     * level.getBlockCollisions, но без блоков, которые заменены «виртуальной» поверхностью (наклонная лента Create:
     * её ступеньки не мешают, вместо них - ровная плита). Если таких поверхностей рядом нет - ровно ванильный способ.
     * Collision boxes of WORLD blocks (in world coordinates) near the area area - like level.getBlockCollisions, but without
     * the blocks replaced by a "virtual" surface (a sloped Create belt: its steps do not get in the way, a flat slab is
     * there instead). If there are no such surfaces nearby - exactly the vanilla way.
     */
    public static void worldBoxes(Player player, AABB area, Consumer<AABB> out) {
        List<MovingSurface> repl = replacing(player, area);
        if (repl.isEmpty()) {
            for (net.minecraft.world.phys.shapes.VoxelShape shape : player.level().getBlockCollisions(player, area)) {
                if (!shape.isEmpty()) {
                    shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> out.accept(new AABB(x0, y0, z0, x1, y1, z1)));
                }
            }
            return;
        }
        net.minecraft.world.level.Level level = player.level();
        net.minecraft.world.phys.shapes.CollisionContext ctx = net.minecraft.world.phys.shapes.CollisionContext.of(player);
        int x0 = net.minecraft.util.Mth.floor(area.minX - 1.0E-7) - 1, x1 = net.minecraft.util.Mth.floor(area.maxX + 1.0E-7) + 1;
        int y0 = net.minecraft.util.Mth.floor(area.minY - 1.0E-7) - 1, y1 = net.minecraft.util.Mth.floor(area.maxY + 1.0E-7) + 1;
        int z0 = net.minecraft.util.Mth.floor(area.minZ - 1.0E-7) - 1, z1 = net.minecraft.util.Mth.floor(area.maxZ + 1.0E-7) + 1;
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    pos.set(x, y, z);
                    net.minecraft.world.level.block.state.BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }
                    boolean replaced = false;
                    for (MovingSurface s : repl) {
                        if (s.replacesWorldBlock(pos)) {
                            replaced = true;
                            break;
                        }
                    }
                    if (replaced) {
                        continue;
                    }
                    net.minecraft.world.phys.shapes.VoxelShape shape = state.getCollisionShape(level, pos, ctx);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    double ox = x, oy = y, oz = z;
                    List<AABB> boxes = new ArrayList<>(2);
                    boolean[] touches = {false};
                    shape.forAllBoxes((a0, b0, c0, a1, b1, c1) -> {
                        AABB bb = new AABB(a0 + ox, b0 + oy, c0 + oz, a1 + ox, b1 + oy, c1 + oz);
                        boxes.add(bb);
                        if (bb.intersects(area)) {
                            touches[0] = true;
                        }
                    });
                    if (touches[0]) {
                        boxes.forEach(out);
                    }
                }
            }
        }
        // 21.12 (стык): соседние блоки продолжены до угла с наклонной плитой
        // joint: neighbouring blocks are continued up to the corner with the sloped slab
        for (MovingSurface s : repl) {
            s.collectJointBoxes(bb -> {
                if (bb.intersects(area)) {
                    out.accept(bb);
                }
            });
        }
    }

    /**
     * 20.12 (шаг 2): свободна ли коробка от блоков мира и твёрдых сущностей (как level.noCollision), не считая
     * блоков, заменённых «виртуальной» поверхностью.
     * Whether the box is free of world blocks and solid entities (like level.noCollision), not counting the blocks replaced
     * by a "virtual" surface.
     */
    public static boolean noWorldCollision(Player player, AABB box) {
        if (replacing(player, box).isEmpty()) {
            return player.level().noCollision(player, box);
        }
        boolean[] hit = {false};
        worldBoxes(player, box, bb -> {
            if (!hit[0] && bb.intersects(box)) {
                hit[0] = true;
            }
        });
        return !hit[0] && player.level().getEntityCollisions(player, box).isEmpty();
    }

    /**
     * Все коробки коллизий движущихся поверхностей, пересекающие мировую область, - в виде
     * (поверхность, локальная коробка). Используется для простых проверок «есть ли тут опора».
     * All collision boxes of moving surfaces that intersect a world area - as (surface, local box). Used for simple checks
     * "is there support here".
     */
    public static void collectBoxes(Player player, AABB worldArea, BiConsumer<MovingSurface, AABB> out) {
        find(player, worldArea, s -> s.collectLocalBoxes(localBounds(s, worldArea), bb -> out.accept(s, bb)));
    }

    /**
     * Осевая коробка в локальных координатах, которая целиком накрывает мировую область
     * (повёрнутая коробка описывается по 8 углам).
     * An axis-aligned box in local coordinates that completely covers a world area (a turned box is described by its 8
     * corners).
     */
    public static AABB localBounds(MovingSurface s, AABB world) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, z0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            Vec3 c = s.toLocal(new Vec3((i & 1) == 0 ? world.minX : world.maxX, (i & 2) == 0 ? world.minY : world.maxY,
                    (i & 4) == 0 ? world.minZ : world.maxZ));
            x0 = Math.min(x0, c.x); y0 = Math.min(y0, c.y); z0 = Math.min(z0, c.z);
            x1 = Math.max(x1, c.x); y1 = Math.max(y1, c.y); z1 = Math.max(z1, c.z);
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }

    /**
     * То же в обратную сторону: мировая осевая коробка вокруг локальной коробки.
     * The same in reverse: a world axis-aligned box around a local box.
     */
    public static AABB worldBounds(MovingSurface s, AABB local) {
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, z0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE, z1 = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            Vec3 c = s.toWorld(new Vec3((i & 1) == 0 ? local.minX : local.maxX, (i & 2) == 0 ? local.minY : local.maxY,
                    (i & 4) == 0 ? local.minZ : local.maxZ));
            x0 = Math.min(x0, c.x); y0 = Math.min(y0, c.y); z0 = Math.min(z0, c.z);
            x1 = Math.max(x1, c.x); y1 = Math.max(y1, c.y); z1 = Math.max(z1, c.z);
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }

    /**
     * Ориентация структуры в мире (поворот «локальное -> мир») как кватернион:
     * куда смотрят её локальные оси X, Y, Z. null - не удалось посчитать.
     * Orientation of a structure in the world (the rotation local -> world) as a quaternion: where its local axes X, Y, Z
     * point. null - could not be computed.
     */
    public static Quaternionf orientation(MovingSurface s) {
        return orientationOf(s.dirToWorld(new Vec3(1, 0, 0)), s.dirToWorld(new Vec3(0, 1, 0)), s.dirToWorld(new Vec3(0, 0, 1)));
    }

    /**
     * Ориентация структуры на долю тика pt (для отрисовки между тиками, см. MovingSurface.toWorldAt).
     * null - структура не умеет позу на долю тика.
     * Orientation of a structure at the tick fraction pt (for drawing between ticks, see MovingSurface.toWorldAt). null -
     * the structure cannot give a pose for a tick fraction.
     */
    public static Quaternionf orientationAt(MovingSurface s, float pt) {
        Vec3 o = s.toWorldAt(Vec3.ZERO, pt);
        Vec3 x = s.toWorldAt(new Vec3(1, 0, 0), pt);
        Vec3 y = s.toWorldAt(new Vec3(0, 1, 0), pt);
        Vec3 z = s.toWorldAt(new Vec3(0, 0, 1), pt);
        if (o == null || x == null || y == null || z == null) {
            return null;
        }
        return orientationOf(x.subtract(o), y.subtract(o), z.subtract(o));
    }

    /**
     * Кватернион поворота по тому, куда смотрят локальные оси X, Y, Z. null - не удалось посчитать.
     * A rotation quaternion from where the local axes X, Y, Z point. null - could not be computed.
     */
    private static Quaternionf orientationOf(Vec3 x, Vec3 y, Vec3 z) {
        Matrix3f m = new Matrix3f(
                (float) x.x, (float) x.y, (float) x.z,
                (float) y.x, (float) y.y, (float) y.z,
                (float) z.x, (float) z.y, (float) z.z);
        Quaternionf q = m.getNormalizedRotation(new Quaternionf());
        if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w)) {
            return null;
        }
        return q.normalize();
    }

    /**
     * Повёрнутый хитбокс игрока для одной структуры (0.6.0): с блоками surface игрок сталкивается не мировой
     * осевой коробкой, а коробкой local - осевой в ЛОКАЛЬНЫХ координатах структуры (там её блоки стоят ровно),
     * то есть ровной относительно палубы/стены. worldRef - мировой хитбокс в той же позиции игрока: если
     * проверяют мировую коробку, сдвинутую на какой-то вектор (обрезка движения), локальная сдвигается на тот же
     * вектор, переведённый в координаты структуры.
     *
     * The player's turned hitbox for one structure: with the blocks of surface the player collides not by the world
     * axis-aligned box but by the box local - axis-aligned in the structure's LOCAL coordinates (its blocks stand straight
     * there), that is, straight relative to the deck or wall. worldRef is the world hitbox at the same position of the
     * player: if a world box shifted by some vector is checked (movement clipping), the local one is shifted by the same
     * vector converted to the structure's coordinates.
     */
    public record Aligned(MovingSurface surface, AABB local, AABB worldRef) {
        /**
         * Локальная коробка для мировой коробки world (той же, что worldRef, но, возможно, сдвинутой).
         * The local box for the world box world (the same as worldRef, but possibly shifted).
         */
        public AABB localAt(AABB world) {
            Vec3 off = world.getCenter().subtract(worldRef.getCenter());
            if (off.lengthSqr() < 1.0E-18) {
                return local;
            }
            return local.move(surface.dirToLocal(off));
        }
    }

    /**
     * Пересекает ли мировая осевая коробка box какой-нибудь блок движущихся структур
     * (точная проверка повёрнутой коробки против блока, теорема о разделяющей оси).
     * Касание не считается пересечением.
     * Whether the world axis-aligned box box intersects any block of moving structures (an exact check of a turned box
     * against a block, the separating axis theorem). Touching is not an intersection.
     */
    public static boolean intersectsAny(Player player, AABB box) {
        return intersectsAny(player, box, true, null, null);
    }

    /**
     * То же, но можно пропустить структуры, с которыми игрока сталкивает их собственный мод (includeNative = false).
     * The same, but structures with which their own mod collides the player can be skipped (includeNative = false).
     */
    public static boolean intersectsAny(Player player, AABB box, boolean includeNative) {
        return intersectsAny(player, box, includeNative, null, null);
    }

    /**
     * Полная проверка.
     * aligned - для своей структуры проверять повёрнутый хитбокс (см. Aligned), а не мировой (может быть null);
     * skip - структуру не проверять вовсе (может быть null): например, при повороте мирового хитбокса на 90 градусов
     * та структура, к которой игрок прилип, не мешает - с ней он сталкивается повёрнутым хитбоксом, а он от
     * поворота мирового не зависит.
     *
     * The full check. aligned - for its structure check the turned hitbox (see Aligned) and not the world one (may be null);
     * skip - do not check this structure at all (may be null): for example, when the world hitbox turns by 90 degrees, the
     * structure the player is attached to does not get in the way - he collides with it by the turned hitbox, and that one
     * does not depend on the turn of the world one.
     */
    public static boolean intersectsAny(Player player, AABB box, boolean includeNative, Aligned aligned, MovingSurface skip) {
        if (!any()) {
            return false;
        }
        AABB shrunk = box.deflate(1.0E-3);
        AABB area = shrunk;
        AABB alignedLocal = null;
        if (aligned != null) {
            alignedLocal = aligned.localAt(box).deflate(1.0E-3);
            // повёрнутая коробка торчит из мировой
            // the turned box sticks out of the world one
            area = area.minmax(worldBounds(aligned.surface(), alignedLocal));
        }
        AABB al = alignedLocal;
        boolean[] hit = {false};
        find(player, area, s -> {
            if (hit[0] || (!includeNative && s.collidesNatively()) || (skip != null && s.equals(skip))) {
                return;
            }
            if (al != null && s.equals(aligned.surface())) {
                // в координатах структуры и её блоки, и повёрнутый хитбокс - осевые коробки: обычная проверка
                // in the structure's coordinates both its blocks and the turned hitbox are axis-aligned boxes: an ordinary
                // check
                s.collectLocalBoxes(al, bb -> {
                    if (!hit[0] && bb.intersects(al)) {
                        hit[0] = true;
                    }
                });
                return;
            }
            Vec3 c = s.toLocal(shrunk.getCenter());
            Vec3[] axes = {s.dirToLocal(new Vec3(1, 0, 0)), s.dirToLocal(new Vec3(0, 1, 0)), s.dirToLocal(new Vec3(0, 0, 1))};
            double[] half = {shrunk.getXsize() * 0.5, shrunk.getYsize() * 0.5, shrunk.getZsize() * 0.5};
            s.collectLocalBoxes(localBounds(s, shrunk), bb -> {
                if (!hit[0] && obbIntersectsAabb(c, axes, half, bb)) {
                    hit[0] = true;
                }
            });
        });
        return hit[0];
    }

    /**
     * Пересечение повёрнутой коробки (центр c, оси axes, полуразмеры half) с осевой коробкой bb:
     * проверяем 15 возможных разделяющих осей. Нет разделяющей оси - пересекаются.
     * Intersection of a turned box (centre c, axes axes, half sizes half) with the axis-aligned box bb: 15 possible
     * separating axes are checked. No separating axis - they intersect.
     */
    static boolean obbIntersectsAabb(Vec3 c, Vec3[] axes, double[] half, AABB bb) {
        Vec3 bc = bb.getCenter();
        double[] bh = {bb.getXsize() * 0.5, bb.getYsize() * 0.5, bb.getZsize() * 0.5};
        Vec3 t = c.subtract(bc);
        Vec3[] world = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        List<Vec3> tests = new ArrayList<>(15);
        for (Vec3 w : world) {
            tests.add(w);
        }
        for (Vec3 a : axes) {
            tests.add(a);
        }
        for (Vec3 w : world) {
            for (Vec3 a : axes) {
                Vec3 cr = w.cross(a);
                if (cr.lengthSqr() > 1.0E-10) {
                    tests.add(cr);
                }
            }
        }
        for (Vec3 l : tests) {
            double rb = bh[0] * Math.abs(l.x) + bh[1] * Math.abs(l.y) + bh[2] * Math.abs(l.z);
            double ra = half[0] * Math.abs(axes[0].dot(l)) + half[1] * Math.abs(axes[1].dot(l)) + half[2] * Math.abs(axes[2].dot(l));
            if (Math.abs(t.dot(l)) > ra + rb) {
                return false;
            }
        }
        return true;
    }

    /**
     * Обрезать движение хитбокса о блоки движущихся структур (ванильное движение их не видит).
     * n - нормаль поверхности, на которой висит игрок (может быть null):
     *  1) сначала движение вдоль поверхности (на наклонной поверхности осевой хитбокс скользит вдоль неё,
     *     не задевая её; по осям мира он бы застревал ступеньками), остаток - по осям мира, как в ванилле;
     *  2) потом движение к поверхности - до касания.
     * Если хитбокс уже внутри структуры (она сама наехала на игрока), разрешаем всё, кроме движения внутрь поверхности.
     * aligned - повёрнутый хитбокс для структуры, к которой игрок прилип (может быть null), см. Aligned.
     * Проверяются только структуры, с которыми мы сталкиваем игрока сами (не collidesNatively).
     *
     * Clip the hitbox movement against the blocks of moving structures (vanilla movement does not see them). n is the normal
     * of the surface the player hangs on (may be null):
     * 1) first the movement along the surface (on a tilted surface an axis-aligned hitbox slides along it without catching
     * it; along the world axes it would get stuck in steps), the rest - along the world axes as in vanilla;
     * 2) then the movement towards the surface - until it touches.
     * If the hitbox is already inside a structure (it ran into the player itself), everything is allowed except moving into
     * the surface. aligned - the turned hitbox for the structure the player is attached to (may be null), see Aligned. Only
     * structures with which we collide the player ourselves are checked (not collidesNatively).
     */
    public static Vec3 clip(Player player, AABB box, Vec3 movement, Vec3 n) {
        return clip(player, box, movement, n, null);
    }

    public static Vec3 clip(Player player, AABB box, Vec3 movement, Vec3 n, Aligned aligned) {
        if (!any() || movement.lengthSqr() < 1.0E-14) {
            return movement;
        }
        if (hits(player, box, aligned)) {
            if (n != null) {
                double d = movement.dot(n);
                if (d < 0.0) {
                    return movement.subtract(n.scale(d));
                }
            }
            return movement;
        }
        if (!hits(player, box.move(movement), aligned)) {
            return movement;
        }
        Vec3 out = Vec3.ZERO;
        AABB cur = box;
        Vec3 rest = movement;
        if (n != null) {
            double d = movement.dot(n);
            Vec3 along = movement.subtract(n.scale(d));
            Vec3 done = sweep(player, cur, along, aligned);
            out = out.add(done);
            cur = cur.move(done);
            Vec3 leftover = along.subtract(done);
            Vec3 axisDone = axisClip(player, cur, leftover, aligned);
            out = out.add(axisDone);
            cur = cur.move(axisDone);
            Vec3 normalDone = sweep(player, cur, n.scale(d), aligned);
            return out.add(normalDone);
        }
        return axisClip(player, cur, rest, aligned);
    }

    /**
     * Задевает ли коробка блоки структур, с которыми игрока сталкиваем мы.
     * Whether the box touches the blocks of structures with which we collide the player.
     */
    private static boolean hits(Player player, AABB box, Aligned aligned) {
        return intersectsAny(player, box, false, aligned, null);
    }

    /**
     * Сдвинуться по вектору v как можно дальше без пересечения (делением пополам).
     * Move along the vector v as far as possible without an intersection (by halving).
     */
    private static Vec3 sweep(Player player, AABB box, Vec3 v, Aligned aligned) {
        if (v.lengthSqr() < 1.0E-14) {
            return Vec3.ZERO;
        }
        if (!hits(player, box.move(v), aligned)) {
            return v;
        }
        double lo = 0.0, hi = 1.0;
        for (int k = 0; k < 10; k++) {
            double mid = (lo + hi) * 0.5;
            if (hits(player, box.move(v.scale(mid)), aligned)) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return v.scale(lo);
    }

    /**
     * Как в ванилле: по осям мира по очереди (Y, X, Z), чтобы вдоль препятствия скользить.
     * As in vanilla: along the world axes in turn (Y, X, Z), so as to slide along an obstacle.
     */
    private static Vec3 axisClip(Player player, AABB box, Vec3 movement, Aligned aligned) {
        double[] m = {movement.x, movement.y, movement.z};
        int[] order = {1, 0, 2};
        AABB cur = box;
        double[] out = new double[3];
        for (int axis : order) {
            double c = m[axis];
            if (Math.abs(c) < 1.0E-9) {
                continue;
            }
            Vec3 step = switch (axis) {
                case 0 -> new Vec3(c, 0, 0);
                case 1 -> new Vec3(0, c, 0);
                default -> new Vec3(0, 0, c);
            };
            Vec3 done = sweep(player, cur, step, aligned);
            out[axis] = switch (axis) {
                case 0 -> done.x;
                case 1 -> done.y;
                default -> done.z;
            };
            cur = cur.move(done);
        }
        return new Vec3(out[0], out[1], out[2]);
    }

    /**
     * Сдвинуть коробку вдоль одной оси мира (0 - X, 1 - Y, 2 - Z).
     * Move the box along one world axis (0 - X, 1 - Y, 2 - Z).
     */
    private static AABB shift(AABB b, int axis, double d) {
        return switch (axis) {
            case 0 -> b.move(d, 0, 0);
            case 1 -> b.move(0, d, 0);
            default -> b.move(0, 0, d);
        };
    }
}
