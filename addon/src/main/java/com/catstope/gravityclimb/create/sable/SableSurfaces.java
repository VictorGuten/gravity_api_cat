package com.catstope.gravityclimb.create.sable;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.MovingSurface;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import com.catstope.gravityclimb.climb.SurfaceMotions;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import com.catstope.gravityclimb.create.GravityClimbCreate;
import com.catstope.gravityclimb.create.contraption.OnShip;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Совместимость с Sable (корабли Create Aeronautics). Корабль - «под-уровень» (SubLevel): его блоки лежат в том же
 * мире, но далеко, в своём «участке» (plot), а в мире корабль показан со сдвигом, поворотом и масштабом (поза).
 * Используется только публичное: контейнер кораблей мира (SubLevelContainer.getContainer, queryIntersecting,
 * getSubLevel по UUID), поза и границы корабля (интерфейсы Sable Companion). Если Sable сам везёт игрока
 * («tracking»), двойного переноса нет: наш перенос ставит игрока в точку корабля, а не сдвигает на разницу.
 * Этот класс грузится, только если Sable установлен (см. GravityClimbCreate).
 */
public final class SableSurfaces {
    private SableSurfaces() {}

    /** Тип сетевого номера для кораблей Sable (см. MovingSurface.NetKey); номер - UUID корабля. */
    private static final int NET_TYPE = 2;

    /**
     * Подключить модуль: источник поверхностей и поиск корабля по UUID.
     */
    public static void init() {
        ShipZones.init(); // 27.12: зоны гравитации тянут корабли / gravity zones pull ships
        MovingSurfaces.register(SableSurfaces::find);
        MovingSurfaces.registerResolver((level, key) -> {
            if (key.type() != NET_TYPE) {
                return null;
            }
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return null;
            }
            SubLevel ship = container.getSubLevel(new UUID(key.a(), key.b()));
            return ship != null && !ship.isRemoved() ? new SableShip(ship, true) : null;
        });
    }

    /**
     * 26.12: лента ли этот блок. Ставит GravityClimbCreate, если установлен Create; без него лент нет.
     * Whether this block is a belt. Set by GravityClimbCreate if Create is installed; without it there are no belts.
     */
    private static volatile Predicate<BlockState> belt = state -> false;

    /** Сообщить, как узнать ленту. / Tell how to recognize a belt. */
    public static void setBeltCheck(Predicate<BlockState> check) {
        belt = check;
    }

    /**
     * 26.12: лента корабля, на которой стоит игрок, или null. Среди блоков у точки (центр кубика у ног или место касания) берём
     * ближайший, на который игрок опирается, - стены сбоку не в счёт. Лента это или нет, решаем только по нему: стоя на палубе
     * рядом с лентой, игрок ехать не должен. Всё в координатах участка корабля.
     * The ship's belt the player stands on, or null. Among the blocks near the point (the foot cube centre or the touch point) the
     * nearest one the player rests on is taken - walls at the side do not count. Only this block decides whether it is a belt: a
     * player standing on the deck next to a belt must not ride. Everything is in the coordinates of the ship's plot.
     */
    static BlockPos beltUnder(Level level, Vec3 point, Vec3 normal, double reach) {
        BlockPos[] best = {null};
        double[] bestDist = {Double.MAX_VALUE};
        AABB near = new AABB(point, point).inflate(reach);
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(near.minX, near.minY, near.minZ),
                BlockPos.containing(near.maxX, near.maxY, near.maxZ))) {
            BlockState state = level.getBlockState(p);
            if (state.isAir()) {
                continue;
            }
            MovingSurface slab = slabOf.at(level, p, state);
            if (slab != null) {
                // наклонная лента: её ступенек для нас нет, но у стыка здесь продолжается соседняя лента
                // a sloped belt: its steps do not exist for us, but at a joint the neighbouring belt continues here
                BlockPos next = slab.jointNeighbour(p);
                if (next != null) {
                    Vec3 centre = Vec3.atCenterOf(p), towards = Vec3.atCenterOf(next).subtract(centre);
                    // кубик на свободном конце: сосед - сам этот блок / a cube at a free end: the neighbour is this very block
                    boolean own = next.equals(p), isBelt = own || belt.test(level.getBlockState(next));
                    slab.collectJointBoxes(box -> {
                        if (own ? BlockPos.containing(box.getCenter()).equals(next) : box.getCenter().subtract(centre).dot(towards) > 0.0) {
                            nearer(box, isBelt ? next : null, point, normal, reach, best, bestDist);
                        }
                    });
                }
                continue;
            }
            BlockPos found = belt.test(state) ? p.immutable() : null;
            for (AABB box : state.getCollisionShape(level, p).toAabbs()) {
                nearer(box.move(p.getX(), p.getY(), p.getZ()), found, point, normal, reach, best, bestDist);
            }
        }
        return best[0];
    }

    /**
     * Для beltUnder: если коробка box ближе прежних, запомнить её ленту found (null - это не лента).
     * For beltUnder: if the box is nearer than the previous ones, remember its belt found (null - it is not a belt).
     */
    private static void nearer(AABB box, BlockPos found, Vec3 point, Vec3 normal, double reach, BlockPos[] best, double[] bestDist) {
        Vec3 d = point.subtract(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY),
                Math.clamp(point.z, box.minZ, box.maxZ));
        double dist = d.length();
        if (dist > reach || dist > 1.0E-4 && d.dot(normal) < 0.5 * dist) {
            return;
        }
        // на шве двух блоков лента важнее / at the seam of two blocks a belt goes first
        if (dist < bestDist[0] - 1.0E-4 || found != null && dist < bestDist[0] + 1.0E-4) {
            bestDist[0] = Math.min(dist, bestDist[0]);
            best[0] = found;
        }
    }

    /** Все плиты наклонных лент в области участка. / All slabs of sloped belts in an area of the plot. */
    @FunctionalInterface
    public interface SlabFinder {
        void find(Level level, AABB area, Consumer<MovingSurface> out);
    }

    /** Плита, в которую входит блок, или null. / The slab a block belongs to, or null. */
    @FunctionalInterface
    public interface SlabAt {
        MovingSurface at(Level level, BlockPos pos, BlockState state);
    }

    private static volatile SlabFinder slabsIn = (level, area, out) -> { };
    private static volatile SlabAt slabOf = (level, pos, state) -> null;

    /**
     * 26.12: подключить наклонные ленты (BeltSlopeSurfaces). Ставит GravityClimbCreate, если установлен Create.
     * Connect sloped belts (BeltSlopeSurfaces). Set by GravityClimbCreate if Create is installed.
     */
    public static void setSlabs(SlabFinder finder, SlabAt at) {
        slabsIn = finder;
        slabOf = at;
    }

    /**
     * 26.12: корабль, в участке которого лежит блок, или null. На корабле с изменённым масштабом плит нет - тоже null.
     * The ship in whose plot a block lies, or null. There are no slabs on a scaled ship - null too.
     */
    public static MovingSurface shipAt(Level level, BlockPos pos) {
        MovingSurface found = SableCompanion.INSTANCE.getContaining(level, pos) instanceof SubLevel ship && !ship.isRemoved()
                ? new SableShip(ship, true) : null;
        return found != null && found.alignsHitbox() ? found : null;
    }

    /**
     * 26.12: корабль, на котором стоит сущность (штука Create), или null. Открытый метод Sable Companion.
     * The ship an entity (a Create contraption) stands on, or null. A public method of Sable Companion.
     */
    public static MovingSurface shipOf(Entity entity) {
        return SableCompanion.INSTANCE.getContaining(entity) instanceof SubLevel ship && !ship.isRemoved()
                ? new SableShip(ship, true) : null;
    }

    /**
     * Источник поверхностей: корабли, чьи границы в мире пересекают область вокруг игрока.
     */
    private static void find(Player player, AABB area, Consumer<MovingSurface> out) {
        SubLevelContainer container = SubLevelContainer.getContainer(player.level());
        if (container == null) {
            return;
        }
        BoundingBox3d box = new BoundingBox3d(area.minX - 0.5, area.minY - 0.5, area.minZ - 0.5,
                area.maxX + 0.5, area.maxY + 0.5, area.maxZ + 0.5);
        boolean climbing = ClimbLogic.state(player).enabled;
        for (SubLevel ship : container.queryIntersecting(box)) {
            if (ship != null && !ship.isRemoved()) {
                SableShip found = new SableShip(ship, climbing);
                out.accept(found);
                if (climbing && found.alignsHitbox()) {
                    // 26.12: наклонные ленты корабля - ровные плиты, как на земле. Без /climb их ведут Create и Sable
                    // the ship's sloped belts are flat slabs, as on the ground. Without /climb Create and Sable handle them
                    slabsIn.find(ship.getLevel(), MovingSurfaces.localBounds(found, area), slab -> out.accept(new OnShip(slab, found)));
                }
            }
        }
    }

    /**
     * Один корабль как движущаяся поверхность.
     */
    /** Внутренний метод Sable не сработал (другая версия Sable) - больше не пытаемся. */
    private static volatile boolean holdBroken;
    /** Снять привязку не удалось (другая версия Sable) - больше не пытаемся, привязка при этом продолжает работать. */
    private static volatile boolean releaseBroken;

    /**
     * climbing - игрок с /climb: ступеньки наклонных лент из блоков корабля убираем, вместо них плиты (OnShip). Равенство - только по
     * кораблю: это одна и та же постройка.
     * climbing - the player has /climb: the steps of sloped belts are removed from the ship's blocks, slabs stand there instead
     * (OnShip). Equality is by the ship only: it is the very same structure.
     */
    private record SableShip(SubLevel ship, boolean climbing) implements MovingSurface {
        @Override
        public boolean equals(Object o) {
            return o instanceof SableShip other && other.ship == ship;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(ship);
        }

        /**
         * Корабль не удалён.
         */
        @Override
        public boolean isValid() {
            return !ship.isRemoved();
        }

        /**
         * Мир -> координаты участка корабля (текущая поза).
         */
        @Override
        public Vec3 toLocal(Vec3 world) {
            return ship.logicalPose().transformPositionInverse(world);
        }

        /**
         * Координаты участка корабля -> мир (текущая поза).
         */
        @Override
        public Vec3 toWorld(Vec3 local) {
            return ship.logicalPose().transformPosition(local);
        }

        /**
         * 26.12: координаты участка -> мир по той позе, по которой Sable рисует корабль в этот момент кадра (renderPose из
         * Sable Companion). Нужна для плавной отрисовки игрока между тиками. На сервере такой позы нет - null.
         * Plot coordinates -> world by the pose by which Sable draws the ship at this moment of the frame (renderPose from
         * Sable Companion). Needed for smooth drawing of the player between ticks. The server has no such pose - null.
         */
        @Override
        public Vec3 toWorldAt(Vec3 local, float pt) {
            return ship instanceof ClientSubLevelAccess drawn ? drawn.renderPose(pt).transformPosition(local) : null;
        }

        /**
         * 26.12: мир -> координаты участка по той же позе (обратное к toWorldAt).
         * World -> plot coordinates by the same pose (the reverse of toWorldAt).
         */
        @Override
        public Vec3 toLocalAt(Vec3 world, float pt) {
            return ship instanceof ClientSubLevelAccess drawn ? drawn.renderPose(pt).transformPositionInverse(world) : null;
        }

        /**
         * 26.12: повёрнутый хитбокс на корабле - да (работает при /climb с любой стороны, см. ClimbLogic.turnsHitbox).
         * Кроме уменьшенного или увеличенного корабля: размер нашей коробки в его координатах был бы неверным, там всё
         * по-старому.
         * The turned hitbox on a ship - yes (works with /climb on any side, see ClimbLogic.turnsHitbox).
         * Except a scaled ship: the size of our box in its coordinates would be wrong, there everything is as before.
         */
        @Override
        public boolean alignsHitbox() {
            org.joml.Vector3dc size = ship.logicalPose().scale();
            return Math.abs(size.x() - 1.0) < 1.0E-3 && Math.abs(size.y() - 1.0) < 1.0E-3 && Math.abs(size.z() - 1.0) < 1.0E-3;
        }

        /**
         * Коробки коллизий блоков корабля в координатах его участка: блоки корабля лежат в том же мире,
         * поэтому читаем их обычным способом.
         */
        @Override
        public void collectLocalBoxes(AABB localArea, Consumer<AABB> out) {
            Level level = ship.getLevel();
            BlockPos min = BlockPos.containing(localArea.minX, localArea.minY, localArea.minZ);
            BlockPos max = BlockPos.containing(localArea.maxX, localArea.maxY, localArea.maxZ);
            if ((long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1) > 4096) {
                return; // защита от огромных областей (сильно уменьшенный корабль, сбой позы)
            }
            boolean slabs = climbing && alignsHitbox();
            if (slabs) {
                // 26.12: ступеньки наклонной ленты не видим (ниже), но соседи у стыка продолжены до угла с плитой. 27.12: стык выступает за блок
                // ленты, поэтому плиты ищем с запасом (slabsIn)
                // the steps of a sloped belt are not seen (below), but the neighbours at a joint are continued up to the corner with the slab. A
                // joint sticks out of the belt's block, so slabs are searched for with a margin (slabsIn)
                slabsIn.find(level, localArea, slab -> slab.collectJointBoxes(bb -> {
                    if (bb.intersects(localArea)) {
                        out.accept(bb);
                    }
                }));
            }
            for (BlockPos p : BlockPos.betweenClosed(min, max)) {
                BlockState state = level.getBlockState(p);
                if (state.isAir()) {
                    continue;
                }
                MovingSurface slab = slabs ? slabOf.at(level, p, state) : null;
                if (slab != null) {
                    continue;
                }
                VoxelShape shape = state.getCollisionShape(level, p);
                if (shape.isEmpty()) {
                    continue;
                }
                double ox = p.getX(), oy = p.getY(), oz = p.getZ();
                shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
                    AABB bb = new AABB(x0 + ox, y0 + oy, z0 + oz, x1 + ox, y1 + oy, z1 + oz);
                    if (bb.intersects(localArea)) {
                        out.accept(bb);
                    }
                });
            }
        }

        /**
         * 26.12: грань продолжения соседа, спрятанная в плите. Центр такой коробки - в блоке самой наклонной ленты.
         * The face of a neighbour's continuation hidden in the slab. The centre of such a box is in a block of the sloped belt itself.
         */
        @Override
        public boolean hidesFace(AABB box, Vec3 localNormal) {
            if (!climbing) {
                return false;
            }
            Level level = ship.getLevel();
            BlockPos pos = BlockPos.containing(box.getCenter());
            MovingSurface slab = slabOf.at(level, pos, level.getBlockState(pos));
            return slab != null && slab.hiddenJointFace(box, localNormal);
        }

        /** 26.12: под ногами у стыка - уже плита наклонной ленты. / Under the feet at a joint there is already the slab of a sloped belt. */
        @Override
        public boolean slabSupports(AABB localArea) {
            boolean[] hit = {false};
            if (climbing) {
                slabsIn.find(ship.getLevel(), localArea.inflate(0.3), slab ->
                        slab.collectLocalBoxes(MovingSurfaces.localBounds(slab, localArea), bb -> hit[0] = true));
            }
            return hit[0];
        }

        /**
         * 26.12: лента Create на корабле везёт прилипшего игрока, как в мире: сверху вперёд, на торце вниз, снизу назад. Скорость и
         * направление - те же, что у ленты в мире (BeltSurfaceMotion через SurfaceMotions), только в координатах участка.
         * A Create belt on a ship carries an attached player as in the world: forward on top, down the end, back underneath. The
         * speed and the direction are the same as for a belt in the world (BeltSurfaceMotion through SurfaceMotions), only in plot
         * coordinates.
         */
        @Override
        public Vec3 surfaceMotion(Player player, Vec3 localPoint, Vec3 localNormal) {
            Level level = ship.getLevel();
            BlockPos pos = beltUnder(level, localPoint, localNormal, player.getBbWidth() * 0.5 + 0.3);
            Vec3 run = pos == null ? null : SurfaceMotions.motionAt(player, pos, level.getBlockState(pos), localNormal);
            if (run == null) {
                return null;
            }
            double into = run.dot(localNormal);
            return into < 0.0 ? run.subtract(localNormal.scale(into)) : run;
        }

        /**
         * 26.12: с Shift по кораблю медленно идём, как по обычным блокам, край держит (решение автора); на ленте - так же, она не везёт.
         * With Shift we walk slowly on a ship as on ordinary blocks, the edge holds (the author's decision); the same on a belt, it
         * does not carry.
         */
        @Override
        public boolean sneakWalks(Player player, Vec3 localPoint, Vec3 localNormal) {
            double top = Math.max(Math.abs(localNormal.x), Math.max(Math.abs(localNormal.y), Math.abs(localNormal.z)));
            if (top <= 0.999) {
                // на ребре - только если это торец ленты, а не её боковина
                // on an edge - only if it is the end of a belt and not its side
                Vec3 axis = sneakRollAxis(player, localPoint, localNormal);
                return axis != null && Math.abs(localNormal.dot(axis)) < 0.35;
            }
            return true;
        }

        /**
         * 26.12: ось вращения ленты корабля под ногами: с Shift через торцы перекатываемся, с боковин не сходим.
         * The axis of the ship's belt underfoot: with Shift the player rolls over the ends and does not leave over the sides.
         */
        @Override
        public Vec3 sneakRollAxis(Player player, Vec3 localPoint, Vec3 localNormal) {
            Level level = ship.getLevel();
            BlockPos pos = beltUnder(level, localPoint, localNormal, player.getBbWidth() * 0.5 + 0.3);
            return pos == null ? null : SurfaceMotions.rollAxisAt(player, pos, level.getBlockState(pos));
        }

        /**
         * Сам корабль.
         */
        @Override
        public Object owner() {
            return ship;
        }

        /**
         * Сетевой номер - UUID корабля (одинаковый на сервере и всех клиентах, по словам авторов Sable).
         */
        @Override
        public NetKey netKey() {
            UUID id = ship.getUniqueId();
            return new NetKey(NET_TYPE, id.getMostSignificantBits(), id.getLeastSignificantBits());
        }

        /**
         * Sable сам сталкивает игрока с кораблями внутри ванильного движения (проверено в игре: в борт упираешься).
         */
        @Override
        public boolean collidesNatively() {
            return true;
        }

        /**
         * Блоки корабля лежат в том же мире (в его участке) - блок под крестовиной можно искать там обычным лучом.
         */
        @Override
        public boolean pickableInLocal() {
            return true;
        }

        /**
         * Sable сам везёт игрока, если тот «отслеживает» (tracking) этот корабль. Проверено в игре: на палубе - да,
         * на борту - обычно нет.
         */
        @Override
        public boolean carriesNatively(Player player) {
            return Sable.HELPER.getTrackingSubLevel(player) == ship;
        }

        /**
         * Sable везёт игрока, который касается корабля, сам - внутри его движения, даже без «tracking»
         * (по F3 на борту и днище: asked 0.000, moved 0.078 при carry 0.080). Наш перенос положения не нужен.
         */
        @Override
        public boolean movesPlayerItself(Player player) {
            // Проверено в игре: даже привязанного (tracking) игрока на борту и днище Sable не двигает
            // (asked 0, moved 0 при подъёме корабля) - везём сами, ставя игрока в его точку корабля.
            return false;
        }

        /**
         * Без «tracking» Sable везёт касающегося корабля игрока только по горизонтали
         * (проверено в игре: полёт вперёд - игрок на месте, подъём/спуск - съезжает со скоростью корабля).
         */
        @Override
        public boolean movesPlayerHorizontallyOnly(Player player) {
            return false;
        }

        /**
         * Привязать игрока к кораблю так же, как Sable привязывает стоящего на палубе (метод Sable
         * {@code sable$setTrackingSubLevel}). Тогда Sable сам везёт, поворачивает и синхронизирует игрока
         * и на борту, и на днище. Это внутренний метод Sable: если в другой версии его нет, просто выключаемся.
         */
        @Override
        public void holdPlayer(Player player) {
            if (holdBroken || !(player instanceof EntityMovementExtension ext)) {
                return;
            }
            try {
                if (ext.sable$getTrackingSubLevel() != ship) {
                    ext.sable$setTrackingSubLevel(ship);
                    ext.sable$setLastTrackingSubLevelID(ship.getUniqueId());
                }
            } catch (LinkageError | RuntimeException e) {
                holdBroken = true;
                GravityClimbCreate.LOGGER.warn("Gravity Climb: could not attach the player to a Sable ship, using own carry", e);
            }
        }

        /**
         * Снять привязку игрока к кораблю (тот же внутренний метод Sable, что и в holdPlayer, но с null): игрок
         * отпрыгнул от борта. Иначе Sable ещё 5-7 тиков считал его едущим на корабле и сдвигал сам, по блоку за тик
         * (по логу [Climb detach]: скорость 0.2-0.5, а сдвиг за тик 1-1.6 блока).
         */
        @Override
        public void releasePlayer(Player player) {
            if (holdBroken || releaseBroken || !(player instanceof EntityMovementExtension ext)) {
                return;
            }
            try {
                if (ext.sable$getTrackingSubLevel() == ship) {
                    ext.sable$setTrackingSubLevel(null);
                    ext.sable$setLastTrackingSubLevelID(null);
                }
            } catch (LinkageError | RuntimeException e) {
                releaseBroken = true;
                GravityClimbCreate.LOGGER.warn("Gravity Climb: could not detach the player from a Sable ship", e);
            }
        }

        /**
         * Сдвиг точки за последний тик корабля: точка, которая была в мире {@code world} при прошлой позе,
         * переводится в координаты корабля и обратно в мир по текущей позе.
         */
        @Override
        public Vec3 lastTickMoveAt(Vec3 world) {
            Vec3 local = ship.lastPose().transformPositionInverse(world);
            return ship.logicalPose().transformPosition(local).subtract(world);
        }

        /**
         * Для F3: «отслеживает» ли игрок этот корабль по мнению Sable (tracking - тогда Sable сам везёт игрока).
         * Наш перенос от этого не зависит (он ставит игрока в точку корабля), строка нужна только для проверки.
         */
        @Override
        public String debugNative(Player player) {
            SubLevel tracking = Sable.HELPER.getTrackingSubLevel(player);
            String orient = "";
            if (EntitySubLevelUtil.hasCustomEntityOrientation(player)) {
                org.joml.Quaterniondc q = EntitySubLevelUtil.getCustomEntityOrientation(player, 1.0F);
                orient = q == null ? " | sable orient: yes" : String.format(" | sable orient: %.1f deg",
                        Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(q.w())))));
            }
            // 26.12: кто сейчас двигает игрока: наш шаг с повёрнутым хитбоксом или Sable
            // who moves the player now: our step with the turned hitbox, or Sable
            orient = orient + (ClimbLogic.stepHandlesContraptions(player) ? " | step: ours, turned hitbox" : " | step: Sable");
            return "sable tracking: " + (tracking == ship ? "this ship" : tracking == null ? "no" : "other ship") + orient;
        }
    }
}
