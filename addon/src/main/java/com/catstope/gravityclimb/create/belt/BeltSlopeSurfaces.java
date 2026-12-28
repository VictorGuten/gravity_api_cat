package com.catstope.gravityclimb.create.belt;

import com.catstope.gravityclimb.climb.MovingSurface;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import com.catstope.gravityclimb.create.contraption.OnShip;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltSlope;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 20.12 (наклонная лента, шаг 2): цепочка наклонных лент Create для нашей физики - одна ровная наклонная плита.
 *
 * В мире ничего не создаётся: лента остаётся обычными блоками, Create про это не знает. Мы только держим описание
 * плиты (несколько чисел: где начало, куда смотрят её оси, длина/ширина/толщина) и отдаём его ядру как неподвижную
 * «штуку» (MovingSurface). Тогда работает та же физика, что на штуках Create: шаг и столкновения в координатах
 * плиты, повёрнутый хитбокс, память стороны. Ступеньки самой ленты (её настоящая коллизия) наша физика не видит
 * (replacesWorldBlock), иначе они снова мешали бы как обычные блоки.
 *
 * Координаты плиты: X - поперёк ленты, Y - нормаль верхней стороны полотна, Z - вдоль ленты вверх по склону.
 * Начало - центр самого нижнего блока цепочки (ось нижнего шкива). Толщина и выход за шкивы - из
 * config/gravity_climb_belt.json (SlabConfig), ширина - по настоящей коллизии блоков ленты.
 *
 * Описание ищется не каждый тик: найденная плита запоминается (для всех блоков цепочки) и переиспользуется, пока
 * её крайние блоки на месте; раз в секунду (20 тиков) пересобирается, чтобы заметить достроенную/сломанную ленту.
 *
 * Ход ленты (21.12): плита неподвижна, но её полотно везёт игрока (surfaceMotion): сверху в одну сторону, снизу
 * в обратную, на торцах - вокруг шкива, на боковинах - нет. Скорость и направление - у настоящей ленты Create.
 * Класс грузится только с установленным Create.
 */
public final class BeltSlopeSurfaces {
    private BeltSlopeSurfaces() {}

    /** Тип сетевого номера для наклонных лент (см. MovingSurface.NetKey; 1 - штука Create, 2 - корабль Sable). */
    private static final int NET_TYPE = 3;
    /** ...и для вставок между двумя наклонными лентами (Bridge). */
    private static final int NET_TYPE_BRIDGE = 4;
    /** Самая длинная цепочка, которую собираем (защита). */
    private static final int MAX_CHAIN = 64;
    /** Через сколько тиков пересобрать описание плиты. */
    private static final long REBUILD_TICKS = 20L;
    /** Больше блоков в области поиска не перебираем (защита от огромных областей). */
    private static final int MAX_SCAN = 4096;
    /** 27.12: на сколько стык выступает за блок ленты - настолько дальше и ищем. / How far a joint sticks out of the belt's block - we search that much farther. */
    private static final double JOINT_REACH = 0.55;

    /** Найденные плиты: для каждого мира (клиент/сервер отдельно) - блок цепочки -> плита. */
    private static final Map<Level, Map<Long, Slab>> CACHE = new WeakHashMap<>();

    /** Подключить: источник поверхностей и поиск по сетевому номеру. */
    public static void init() {
        MovingSurfaces.register(BeltSlopeSurfaces::find);
        MovingSurfaces.registerResolver((level, key) -> {
            if (key.type() == NET_TYPE_BRIDGE) {
                Slab slab = slabAt(level, BlockPos.of(key.a()));
                if (slab == null) {
                    return null;
                }
                for (Bridge b : slab.bridges()) {
                    if (b.netKey().equals(key)) {
                        return placed(level, slab.start, b);
                    }
                }
                return null;
            }
            if (key.type() != NET_TYPE) {
                return null;
            }
            BlockPos pos = BlockPos.of(key.a());
            Slab slab = slabAt(level, pos);
            return slab != null && slab.start.equals(pos) ? placed(level, pos, slab) : null;
        });
    }

    /**
     * 26.12: корабль, в участке которого лежит блок (null - блок в обычном мире). Ставит SableSurfaces; без Sable кораблей нет.
     * The ship in whose plot a block lies (null - the block is in the ordinary world). Set by SableSurfaces; no ships without Sable.
     */
    private static volatile BiFunction<Level, BlockPos, MovingSurface> shipAt = (level, pos) -> null;

    /** Сообщить, как узнать корабль по блоку. / Tell how to find a ship by a block. */
    public static void setShipFinder(BiFunction<Level, BlockPos, MovingSurface> finder) {
        shipAt = finder;
    }

    /** Плита как она стоит в мире: сама по себе или на корабле (OnShip). / The slab as it stands in the world: by itself or on a ship (OnShip). */
    private static MovingSurface placed(Level level, BlockPos pos, MovingSurface slab) {
        MovingSurface ship = shipAt.apply(level, pos);
        return ship == null ? slab : new OnShip(slab, ship);
    }

    /**
     * 26.12: плита, в которую входит блок (для кораблей, SableSurfaces), или null - это не наклонная лента.
     * The slab a block belongs to (for ships, SableSurfaces), or null - it is not a sloped belt.
     */
    public static MovingSurface slabOf(Level level, BlockPos pos, BlockState state) {
        return isSlope(state) ? slabAt(level, pos) : null;
    }

    /** Источник: все плиты наклонных лент, блоки которых есть в области. */
    private static void find(Player player, AABB area, Consumer<MovingSurface> out) {
        slabsIn(player.level(), area, out);
    }

    /**
     * 26.12: плиты и вставки, блоки которых есть в области (координаты блоков: мир или участок корабля).
     * Slabs and inserts whose blocks are in the area (block coordinates: the world or a ship's plot).
     */
    public static void slabsIn(Level level, AABB area, Consumer<MovingSurface> out) {
        int x0 = (int) Math.floor(area.minX - JOINT_REACH), x1 = (int) Math.floor(area.maxX + JOINT_REACH);
        int y0 = (int) Math.floor(area.minY - JOINT_REACH), y1 = (int) Math.floor(area.maxY + JOINT_REACH);
        int z0 = (int) Math.floor(area.minZ - JOINT_REACH), z1 = (int) Math.floor(area.maxZ + JOINT_REACH);
        if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > MAX_SCAN) {
            return;
        }
        List<MovingSurface> found = null;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    pos.set(x, y, z);
                    if (!isSlope(level.getBlockState(pos))) {
                        continue;
                    }
                    Slab slab = slabAt(level, pos);
                    if (slab == null) {
                        continue;
                    }
                    if (found == null) {
                        found = new ArrayList<>(1);
                    }
                    if (!found.contains(slab)) {
                        found.add(slab);
                        out.accept(slab);
                        for (Bridge b : slab.bridges()) {
                            if (!found.contains(b)) {
                                found.add(b);
                                out.accept(b);
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean isBelt(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof BeltBlock;
    }

    /** Наклонная лента (вверх/вниз по склону, не «на боку»). */
    private static boolean isSlope(BlockState state) {
        if (!(state.getBlock() instanceof BeltBlock)) {
            return false;
        }
        BeltSlope slope = state.getValue(BeltBlock.SLOPE);
        return slope == BeltSlope.UPWARD || slope == BeltSlope.DOWNWARD;
    }

    /**
     * Шаг цепочки от блока к следующему по склону (в блоках): на 1 по направлению ленты и на 1 вверх/вниз.
     * Полотно при UPWARD поднимается к HORIZONTAL_FACING (проверено по коду Create, см. BeltSurfaceMotion).
     */
    private static BlockPos chainStep(BlockState state) {
        Direction f = state.getValue(BeltBlock.HORIZONTAL_FACING);
        int dy = state.getValue(BeltBlock.SLOPE) == BeltSlope.UPWARD ? 1 : -1;
        return new BlockPos(f.getStepX(), dy, f.getStepZ());
    }

    /** Тот же шаг, всегда вверх по склону. */
    private static BlockPos upStep(BlockState state) {
        BlockPos d = chainStep(state);
        return d.getY() > 0 ? d : new BlockPos(-d.getX(), -d.getY(), -d.getZ());
    }

    /** Плита, в которую входит блок pos (из памяти или собрать заново), или null. */
    private static Slab slabAt(Level level, BlockPos pos) {
        Map<Long, Slab> map;
        synchronized (CACHE) {
            map = CACHE.computeIfAbsent(level, l -> new HashMap<>());
        }
        long now = level.getGameTime();
        synchronized (map) {
            Slab cached = map.get(pos.asLong());
            if (cached != null && now - cached.builtAt < REBUILD_TICKS && now >= cached.builtAt && cached.isValid()) {
                return cached;
            }
        }
        Slab slab = build(level, pos, now);
        synchronized (map) {
            if (map.size() > 4096) {
                map.clear(); // защита: старые записи не копим бесконечно
            }
            if (slab != null) {
                for (int i = 0; i < slab.count; i++) {
                    map.put(slab.start.offset(slab.step.getX() * i, i, slab.step.getZ() * i).asLong(), slab);
                }
            } else {
                map.remove(pos.asLong());
            }
        }
        return slab;
    }

    /** Собрать плиту по цепочке наклонных лент, в которую входит pos. */
    private static Slab build(Level level, BlockPos pos, long now) {
        BlockState state = level.getBlockState(pos);
        if (!isSlope(state)) {
            return null;
        }
        BlockPos up = upStep(state);
        // вниз по склону до начала цепочки
        BlockPos start = pos;
        for (int i = 0; i < MAX_CHAIN; i++) {
            BlockPos prev = start.subtract(up);
            if (!sameChain(level.getBlockState(prev), up)) {
                break;
            }
            start = prev;
        }
        // вверх по склону - считаем блоки
        int count = 1;
        while (count < MAX_CHAIN && sameChain(level.getBlockState(start.offset(up.getX() * count, count, up.getZ() * count)), up)) {
            count++;
        }

        // оси плиты в мире
        Vec3 u = new Vec3(up.getX(), 1.0, up.getZ()).normalize();          // вдоль ленты вверх по склону (Z плиты)
        Vec3 worldUp = new Vec3(0.0, 1.0, 0.0);
        Vec3 n = worldUp.subtract(u.scale(worldUp.dot(u))).normalize();      // нормаль верхней стороны (Y плиты)
        Vec3 w = n.cross(u);                                                 // поперёк (X плиты); w x n = u
        Vec3 origin = Vec3.atCenterOf(start);

        // 20.12 (2): толщина плиты - своя (JSON), не по коллизии: у крайних блоков (шкив) коллизия почти целый блок,
        // и плита по ней раздувалась - игрок висел высоко над лентой. Плита идёт по оси шкивов (через центры блоков),
        // по halfThickness вверх и вниз (+ сдвиг offset); на концах выходит за ось шкива на endExtra (лента огибает шкив).
        // Ширина - по настоящей коллизии (поперёк ленты она правильная).
        double[] wMin = {Double.MAX_VALUE}, wMax = {-Double.MAX_VALUE};
        for (int i = 0; i < count; i++) {
            BlockPos p = start.offset(up.getX() * i, i, up.getZ() * i);
            VoxelShape shape = level.getBlockState(p).getCollisionShape(level, p);
            double ox = p.getX(), oy = p.getY(), oz = p.getZ();
            shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
                for (int k = 0; k < 8; k++) {
                    Vec3 c = new Vec3((k & 1) == 0 ? x0 + ox : x1 + ox, (k & 2) == 0 ? y0 + oy : y1 + oy,
                            (k & 4) == 0 ? z0 + oz : z1 + oz).subtract(origin);
                    double lx = c.dot(w);
                    wMin[0] = Math.min(wMin[0], lx);
                    wMax[0] = Math.max(wMax[0], lx);
                }
            });
        }
        if (wMin[0] > wMax[0]) {
            wMin[0] = -0.5; // у ленты нет коллизии - ширина как у блока
            wMax[0] = 0.5;
        }
        SlabConfig cfg = SlabConfig.get();
        double length = (count - 1) * Math.sqrt(2.0); // от оси нижнего шкива до оси верхнего
        // 21.12 (стык): если к концу ленты вплотную стоит горизонтальная лента или блок - свести поверхности в ровный угол
        Direction out = Direction.getNearest(up.getX(), 0.0, up.getZ());
        BlockPos endPos = start.offset(up.getX() * (count - 1), count - 1, up.getZ() * (count - 1));
        Joint lower = Joint.find(level, start, out.getOpposite(), false, cfg.halfThickness - cfg.offset, cfg.halfThickness + cfg.offset);
        Joint upper = Joint.find(level, endPos, out, true, cfg.halfThickness + cfg.offset, cfg.halfThickness - cfg.offset);
        // 21.12 (4): над верхним (под нижним) концом стоит вертикальная лента - тот же стык, повёрнутый на 90°. Важнее
        // обычного блока сбоку, но не горизонтальной ленты
        Joint lowVertical = Joint.findVertical(level, start, out.getOpposite(), Direction.DOWN, cfg.halfThickness + cfg.offset, cfg.halfThickness - cfg.offset);
        Joint highVertical = Joint.findVertical(level, endPos, out, Direction.UP, cfg.halfThickness - cfg.offset, cfg.halfThickness + cfg.offset);
        if (lowVertical != null && (lower == null || !isBelt(level, lower.neighbour))) {
            lower = lowVertical;
        }
        if (highVertical != null && (upper == null || !isBelt(level, upper.neighbour))) {
            upper = highVertical;
        }
        // 21.12 (3): к концу подходит другая наклонная лента углом («<», «>», домик, ложбинка) - между шкивами вставка
        Bridge lowerBridge = lower == null ? Bridge.find(level, start, up, false, cfg) : null;
        Bridge upperBridge = upper == null ? Bridge.find(level, endPos, up, true, cfg) : null;
        // 26.12: свободный конец - кубик по форме шкива, как видно глазами (решение автора: кубик, склон, кубик)
        // a free end is a cube shaped like the pulley, as it looks (the author's decision: a cube, the slope, a cube)
        if (lower == null && lowerBridge == null) {
            lower = Joint.cube(level, start, out.getOpposite(), false, cfg.halfThickness - cfg.offset, cfg.bridge);
        }
        if (upper == null && upperBridge == null) {
            upper = Joint.cube(level, endPos, out, true, cfg.halfThickness + cfg.offset, cfg.bridge);
        }
        double lowEnd = lower != null ? lower.extra : lowerBridge != null ? lowerBridge.extraAt(start) : cfg.endExtra;
        double highEnd = upper != null ? upper.extra : upperBridge != null ? upperBridge.extraAt(endPos) : cfg.endExtra;
        AABB box = new AABB(wMin[0], cfg.offset - cfg.halfThickness, -lowEnd, wMax[0], cfg.offset + cfg.halfThickness, length + highEnd);
        return new Slab(level, start.immutable(), up, count, origin, w, n, u, box, now, lower, upper, lowerBridge, upperBridge);
    }

    /**
     * 21.12: стык конца наклонной ленты (блок pos) с соседом neighbour на той же высоте (горизонтальная лента, целый блок).
     * Плита сама по себе торчит над соседней лентой на ~0.15 - камера ныряла бы. Поэтому на внешнем углу стыка (у верхнего
     * конца - сверху, у нижнего - снизу) плиту обрезаем ровно там, где её плоскость встречает плоскость соседа (extra -
     * выход за ось шкива), а соседа продолжаем коробкой box (в мире) внутрь блока шкива до этого же ребра.
     * Внутренний угол с другой стороны обычно получается сам: коробка уходит внутрь плиты. Если сосед высокий (целый
     * блок) и коробка до плиты там не достаёт - щель закрывает тонкая полоска plate (иначе null).
     */
    record Joint(BlockPos neighbour, double extra, AABB box, AABB plate, Direction toward) {
        /**
         * 26.12: кубик на свободном конце ленты - как кусочек горизонтальной ленты внутри самого блока шкива. Торец плиты нависал под 45°,
         * и с пола на ленту спереди было не залезть; у кубика отвесная стенка. Сосед стыка - сам блок pos: везёт эта же лента.
         * Над полом кубик доходит до пола.
         * 27.12 (0.9.29, идея автора): рядом шкив вертикальной ленты - вставка (inserts). Без неё между лентами щель в 4 пикселя и уступ в 2-3.
         * Сбоку: полоска plate от кубика до торца соседки, вровень с торцом; где торца нет - вровень с кубиком. Под верхним концом или над
         * нижним: кубик снаружи вровень с соседкой и доходит до неё.
         * A cube at the free end of a belt - like a piece of a horizontal belt inside the pulley's own block. The slab's end hung at 45
         * degrees, and it was impossible to climb onto the belt from the front; the cube has a vertical wall. The joint's neighbour is the
         * block pos itself: the same belt carries. Above a floor the cube reaches the floor.
         * A pulley of a vertical belt is next to it - an insert (inserts; the author's idea). Without it there is a 4-pixel slit between the
         * belts and a 2-3 pixel ledge. At the side: the strip plate from the cube to the neighbour's end, level with that end; where there is
         * no end - level with the cube. Under an upper end or above a lower one: the cube's outside is level with the neighbour and reaches it.
         */
        static Joint cube(Level level, BlockPos pos, Direction out, boolean top, double plane, boolean inserts) {
            double height = 0.3125, side = 0.4375; // как у горизонтальной ленты Create / as a horizontal Create belt
            double extra = height * Math.sqrt(2.0) - plane;
            BlockPos below = pos.below();
            boolean floor = !top && net.minecraft.world.level.block.Block.isFaceFull(
                    level.getBlockState(below).getCollisionShape(level, below), Direction.UP);
            AABB b = new AABB(0.5 - side, 0.0, 0.5 - side, 0.5 + side, 1.0, 0.5 + side);
            Direction.Axis a = out.getAxis();
            boolean positive = out.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            double from = (extra - plane) * Math.sqrt(0.5), y0 = floor ? 0.0 : 0.5 - height, y1 = 0.5 + height;
            AABB plate = null;
            BlockPos beside = pos.relative(out), next = pos.relative(top ? Direction.DOWN : Direction.UP);
            if (inserts && isVertical(level, beside, a)) {
                boolean openUp = !isVertical(level, beside.above(), a), openDown = !isVertical(level, beside.below(), a);
                AABB n = level.getBlockState(beside).getCollisionShape(level, beside).bounds();
                double p0 = openDown ? n.minY : 0.5 - height, p1 = openUp ? n.maxY : 0.5 + height, start = from;
                if (top ? openUp : openDown) {
                    // внешний угол: плиту продлеваем до плоскости вставки / an outer corner: the slab is continued up to the insert's plane
                    extra = (top ? p1 - 0.5 : 0.5 - p0) * Math.sqrt(2.0) - plane;
                    start = (extra - plane) * Math.sqrt(0.5);
                }
                plate = extension(pos, pos, a, positive, b, start, openUp || openDown ? 0.95 : 0.75, p0, p1);
            } else if (inserts && isVertical(level, next, a)) {
                AABB n = level.getBlockState(next).getCollisionShape(level, next).toAabbs().stream()
                        .max(java.util.Comparator.comparingDouble(bb -> bb.max(a) - bb.min(a))).orElse(b);
                side = positive ? n.max(a) - 0.5 : 0.5 - n.min(a);
                y0 = top ? -0.1 : y0;
                y1 = top ? y1 : 1.1;
            }
            return new Joint(pos.immutable(), extra, extension(pos, pos, a, positive, b, from, side, y0, y1), plate, out);
        }

        /** Вертикальная лента, которая крутится в той же плоскости (axis). / A vertical belt running in the same plane (axis). */
        private static boolean isVertical(Level level, BlockPos pos, Direction.Axis axis) {
            BlockState state = level.getBlockState(pos);
            return state.getBlock() instanceof BeltBlock && state.getValue(BeltBlock.SLOPE) == BeltSlope.VERTICAL
                    && state.getValue(BeltBlock.HORIZONTAL_FACING).getAxis() == axis && !state.getCollisionShape(level, pos).isEmpty();
        }

        /**
         * 21.12 (4): стык с вертикальной лентой: toward - вверх от верхнего конца или вниз от нижнего, out - наружу от
         * конца наклонной ленты. Зеркально обычному стыку: внешний угол со стороны out (plane - плоскость плиты там),
         * внутренний - с обратной (inner). Вертикальную ленту продолжаем до угла, плиту подрезаем под её плоскость.
         * Обычный блок на этом месте - стена, стык не делаем. null - вертикальной ленты нет.
         */
        static Joint findVertical(Level level, BlockPos pos, Direction out, Direction toward, double plane, double inner) {
            BlockPos np = pos.relative(toward);
            BlockState state = level.getBlockState(np);
            if (!(state.getBlock() instanceof BeltBlock) || state.getValue(BeltBlock.SLOPE) != BeltSlope.VERTICAL
                    || state.getValue(BeltBlock.HORIZONTAL_FACING).getAxis() != out.getAxis()) {
                return null;
            }
            VoxelShape shape = state.getCollisionShape(level, np);
            if (shape.isEmpty()) {
                return null;
            }
            AABB b = shape.bounds();
            Direction.Axis a = out.getAxis();
            boolean positive = out.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            double height = positive ? b.max(a) - 0.5 : 0.5 - b.min(a);      // плоскость ленты от оси шкива, внешняя сторона
            double innerHeight = positive ? 0.5 - b.min(a) : b.max(a) - 0.5; // ...и внутренняя
            double extra = Math.max(-0.3, Math.min(0.6, height * Math.sqrt(2.0) - plane));
            double from = (extra - plane) * Math.sqrt(0.5);
            double innerFrom = inner * Math.sqrt(2.0) - innerHeight - 0.1;
            AABB box = verticalPart(pos, b, out, toward, from, -innerHeight, height);
            AABB plate = innerFrom >= from ? null : verticalPart(pos, b, out, toward, innerFrom, -innerHeight, 0.05 - innerHeight);
            return new Joint(np.immutable(), extra, box, plate, toward);
        }

        /** Коробка в мире: вдоль toward от from до 0.6 от оси шкива pos, вдоль out от s0 до s1, ширина - как у ленты b. */
        private static AABB verticalPart(BlockPos pos, AABB b, Direction out, Direction toward, double from, double s0, double s1) {
            Vec3 c = Vec3.atCenterOf(pos);
            Vec3 t = Vec3.atLowerCornerOf(toward.getNormal()), o = Vec3.atLowerCornerOf(out.getNormal());
            boolean alongX = out.getAxis() == Direction.Axis.X;
            double w0 = (alongX ? b.minZ : b.minX) - 0.5, w1 = (alongX ? b.maxZ : b.maxX) - 0.5;
            Vec3 w = alongX ? new Vec3(0.0, 0.0, 1.0) : new Vec3(1.0, 0.0, 0.0);
            return new AABB(c.add(t.scale(from)).add(o.scale(s0)).add(w.scale(w0)), c.add(t.scale(0.6)).add(o.scale(s1)).add(w.scale(w1)));
        }

        /** Грань коробки, смотрящая от соседа внутрь плиты. */
        boolean hides(AABB bb, Vec3 normal) {
            return (bb.equals(box) || bb.equals(plate)) && normal.dot(Vec3.atLowerCornerOf(toward.getNormal())) < -0.5;
        }

        /**
         * out - наружу от конца ленты; top - верхний конец; plane - от оси шкивов до плоскости плиты на внешнем углу,
         * inner - то же на внутреннем.
         * null - соседа нет или его форма не подходит.
         */
        static Joint find(Level level, BlockPos pos, Direction out, boolean top, double plane, double inner) {
            BlockPos np = pos.relative(out);
            BlockState state = level.getBlockState(np);
            if (state.isAir() || isSlope(state)) {
                return null;
            }
            VoxelShape shape = state.getCollisionShape(level, np);
            if (shape.isEmpty()) {
                return null;
            }
            boolean belt = state.getBlock() instanceof BeltBlock && state.getValue(BeltBlock.SLOPE) == BeltSlope.HORIZONTAL
                    && state.getValue(BeltBlock.HORIZONTAL_FACING).getAxis() == out.getAxis();
            if (!belt && shape.toAabbs().size() != 1) {
                return null; // ступеньки, заборы и т.п. - как раньше
            }
            AABB b = shape.bounds(); // в координатах блока, 0..1
            Direction.Axis a = out.getAxis();
            Direction.Axis cross = a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
            boolean positive = out.getAxisDirection() == Direction.AxisDirection.POSITIVE;
            double inset = positive ? b.min(a) : 1.0 - b.max(a); // отступ соседа от общей границы (у конца ленты 1/16)
            if (inset > 0.1 || b.minY > 0.4 || b.maxY < 0.6 || b.max(cross) - b.min(cross) < 0.5) {
                return null;
            }
            double height = top ? b.maxY - 0.5 : 0.5 - b.minY; // плоскость соседа от оси шкива на внешнем углу
            double extra = Math.max(-0.3, Math.min(0.6, height * Math.sqrt(2.0) - plane));
            double from = (extra - plane) * Math.sqrt(0.5);     // ребро: сколько от оси шкива наружу
            double to = 0.6;                                    // чуть внутрь соседа, чтобы не было щели
            AABB box = extension(pos, np, a, positive, b, from, to, b.minY, b.maxY);
            double innerHeight = top ? 0.5 - b.minY : b.maxY - 0.5; // плоскость соседа на внутреннем углу
            double innerFrom = inner * Math.sqrt(2.0) - innerHeight - 0.1; // встреча с плитой и ещё 0.1 внутрь неё
            AABB plate = innerFrom >= from ? null
                    : extension(pos, np, a, positive, b, innerFrom, to, top ? b.minY : b.maxY - 0.05, top ? b.minY + 0.05 : b.maxY);
            return new Joint(np.immutable(), extra, box, plate, out);
        }

        /** Коробка в мире: наружу от оси шкива блока pos от from до to, по высоте y0..y1 и ширине b - как у соседа np. */
        private static AABB extension(BlockPos pos, BlockPos np, Direction.Axis a, boolean positive, AABB b,
                                      double from, double to, double y0, double y1) {
            Vec3 c = Vec3.atCenterOf(pos);
            double centre = a == Direction.Axis.X ? c.x : c.z;
            double a0 = positive ? centre + from : centre - to, a1 = positive ? centre + to : centre - from;
            return a == Direction.Axis.X
                    ? new AABB(a0, np.getY() + y0, np.getZ() + b.minZ, a1, np.getY() + y1, np.getZ() + b.maxZ)
                    : new AABB(np.getX() + b.minX, np.getY() + y0, a0, np.getX() + b.maxX, np.getY() + y1, a1);
        }

        void collect(Consumer<AABB> out) {
            out.accept(box);
            if (plate != null) {
                out.accept(plate);
            }
        }
    }

    /** Блок - наклонная лента той же цепочки (её склон идёт по той же линии, в любую сторону хода). */
    private static boolean sameChain(BlockState state, BlockPos up) {
        return isSlope(state) && upStep(state).equals(up);
    }

    /**
     * 20.12 (2): размеры плиты из файла config/gravity_climb_belt.json - чтобы подбирать прямо в игре без пересборки
     * (плита пересобирается раз в секунду). Нет файла - создаём со значениями по умолчанию. Ошибка в файле - берём
     * значения по умолчанию и пишем в лог.
     *  halfThickness - половина толщины плиты (от оси шкивов вверх и вниз);
     *  offset        - сдвиг плиты по нормали полотна (+ вверх), если ноги висят над лентой или проваливаются;
     *  endExtra      - насколько плита выходит за ось шкива на концах;
     *  bridge        - вставка между двумя наклонными лентами углом: true - есть, false - убрать;
     *  bridgeOut     - насколько вставка выступает наружу от осей шкивов (больше - дальше от лент; концы лент
     *                  подрезаются под неё сами, угол остаётся без ступеньки);
     *  bridgeWidth   - ширина вставки поперёк ленты (лента - 0.875);
     *  bridgeExtra   - удлинить (+) или укоротить (-) вставку с каждого конца.
     */
    static final class SlabConfig {
        double halfThickness = 0.33; // подобрано автором в игре 20.12
        double offset = 0.0;
        double endExtra = 0.33;
        /** 21.12 (3): вставка между двумя наклонными лентами, сходящимися углом (Bridge). */
        boolean bridge = true;
        double bridgeOut = 0.467;
        double bridgeWidth = 0.875;
        double bridgeExtra = 0.0;

        private static SlabConfig current = new SlabConfig();
        private static long loadedStamp = Long.MIN_VALUE;
        private static long checkedAt = 0L;

        private com.google.gson.JsonObject toJson() {
            com.google.gson.JsonObject o = new com.google.gson.JsonObject();
            o.addProperty("halfThickness", halfThickness);
            o.addProperty("offset", offset);
            o.addProperty("endExtra", endExtra);
            o.addProperty("bridge", bridge);
            o.addProperty("bridgeOut", bridgeOut);
            o.addProperty("bridgeWidth", bridgeWidth);
            o.addProperty("bridgeExtra", bridgeExtra);
            return o;
        }

        static synchronized SlabConfig get() {
            long nowMs = System.currentTimeMillis();
            if (nowMs - checkedAt < 500L && loadedStamp != Long.MIN_VALUE) {
                return current;
            }
            checkedAt = nowMs;
            java.nio.file.Path file = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("gravity_climb_belt.json");
            long stamp = 0L;
            try {
                if (!java.nio.file.Files.exists(file)) {
                    java.nio.file.Files.writeString(file,
                            new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(new SlabConfig().toJson()));
                }
                stamp = java.nio.file.Files.getLastModifiedTime(file).toMillis();
                if (stamp != loadedStamp) {
                    com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file))
                            .getAsJsonObject();
                    SlabConfig c = new SlabConfig();
                    if (o.has("halfThickness")) c.halfThickness = Math.max(0.02, o.get("halfThickness").getAsDouble());
                    if (o.has("offset")) c.offset = o.get("offset").getAsDouble();
                    if (o.has("endExtra")) c.endExtra = Math.max(0.0, o.get("endExtra").getAsDouble());
                    if (o.has("bridge")) c.bridge = o.get("bridge").getAsBoolean();
                    if (o.has("bridgeOut")) c.bridgeOut = Math.max(0.1, Math.min(0.9, o.get("bridgeOut").getAsDouble()));
                    if (o.has("bridgeWidth")) c.bridgeWidth = Math.max(0.05, Math.min(3.0, o.get("bridgeWidth").getAsDouble()));
                    if (o.has("bridgeExtra")) c.bridgeExtra = Math.max(-0.4, Math.min(0.5, o.get("bridgeExtra").getAsDouble()));
                    current = c;
                    loadedStamp = stamp;
                    if (!o.keySet().containsAll(c.toJson().keySet())) {
                        // файл от прошлой версии: дописать новые настройки, старые значения сохранить
                        java.nio.file.Files.writeString(file,
                                new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(c.toJson()));
                        loadedStamp = java.nio.file.Files.getLastModifiedTime(file).toMillis();
                    }
                    com.catstope.gravityclimb.create.GravityClimbCreate.LOGGER.info(
                            "Gravity Climb: belt slab config loaded (halfThickness {}, offset {}, endExtra {})",
                            c.halfThickness, c.offset, c.endExtra);
                }
            } catch (Exception e) {
                loadedStamp = stamp; // не спамить лог каждые полсекунды: следующая попытка - после правки файла
                current = new SlabConfig();
                com.catstope.gravityclimb.create.GravityClimbCreate.LOGGER.warn(
                        "Gravity Climb: cannot read config/gravity_climb_belt.json, using defaults: {}", e.toString());
            }
            return current;
        }
    }

    /**
     * 21.12 (3, идея автора): вставка между двумя наклонными лентами, которые сходятся углом: одна над другой («<», «>»)
     * или рядом (домик, ложбинка). Между круглыми шкивами на внешнем углу была выемка - игрок проваливался в неё и
     * застревал. Вставка - невидимая маленькая ровная лента от шкива до шкива: вместо выемки два поворота по 45°.
     * Везёт, только если обе ленты крутятся в одну сторону по кругу; иначе - просто стенка. Размеры - SlabConfig.
     * Координаты - оси мира, начало - центр блока шкива p.
     */
    static final class Bridge implements MovingSurface {
        final Level level;
        final BlockPos p, q;
        final BlockState ps, qs;
        final Vec3 origin;
        final AABB box;
        final double extraP, extraQ;

        private Bridge(Level level, BlockPos p, BlockPos q, AABB box, double extraP, double extraQ) {
            this.level = level;
            this.p = p;
            this.q = q;
            this.ps = level.getBlockState(p);
            this.qs = level.getBlockState(q);
            this.origin = Vec3.atCenterOf(p);
            this.box = box;
            this.extraP = extraP;
            this.extraQ = extraQ;
        }

        /** На сколько лента с концом pos выходит за ось шкива, чтобы её ребро легло на плоскость вставки. */
        double extraAt(BlockPos pos) {
            return pos.equals(p) ? extraP : extraQ;
        }

        /** Вставка у конца pos ленты (up - шаг вверх по склону, top - верхний конец) или null - подходящей соседки нет. */
        static Bridge find(Level level, BlockPos pos, BlockPos up, boolean top, SlabConfig cfg) {
            if (!cfg.bridge) {
                return null;
            }
            Direction out = Direction.getNearest(top ? up.getX() : -up.getX(), 0.0, top ? up.getZ() : -up.getZ());
            BlockPos mirrored = new BlockPos(-up.getX(), 1, -up.getZ());
            Direction vertical = top ? Direction.UP : Direction.DOWN;
            // друг над другом: у нашего верхнего конца начинается соседка, у нижнего - кончается
            if (isEnd(level, pos.relative(vertical), mirrored, !top) && noJoint(level, pos, out, cfg)
                    && noJoint(level, pos.relative(vertical), out, cfg)) {
                return make(level, pos, vertical, out, top, !top, cfg);
            }
            // рядом: два верхних конца (домик) или два нижних (ложбинка)
            if (isEnd(level, pos.relative(out), mirrored, top) && noVertical(level, pos, out, vertical)
                    && noVertical(level, pos.relative(out), out, vertical)) {
                return make(level, pos, out, vertical, !top, !top, cfg);
            }
            return null;
        }

        /** Сосед pos.relative(out) - лента или блок, к которому ведёт свой стык (Joint): вставка не нужна. */
        private static boolean noJoint(Level level, BlockPos pos, Direction out, SlabConfig cfg) {
            return Joint.find(level, pos, out, true, cfg.halfThickness, cfg.halfThickness) == null;
        }

        /** Нет вертикальной ленты, к которой у этого конца свой стык. */
        private static boolean noVertical(Level level, BlockPos pos, Direction out, Direction toward) {
            return Joint.findVertical(level, pos, out, toward, 0.33, 0.33) == null;
        }

        /** Блок pos - конец (top - верхний) наклонной ленты с шагом вверх up. */
        private static boolean isEnd(Level level, BlockPos pos, BlockPos up, boolean top) {
            return sameChain(level.getBlockState(pos), up)
                    && !sameChain(level.getBlockState(top ? pos.offset(up) : pos.subtract(up)), up);
        }

        /**
         * along - от шкива pos к шкиву соседки, face - куда смотрит вставка. Внешняя сторона ленты - нижняя (under) или
         * верхняя: своя для нас и для соседки. Концы - там, где плоскость ленты встречает плоскость вставки.
         */
        private static Bridge make(Level level, BlockPos pos, Direction along, Direction face, boolean under, boolean underOther,
                                   SlabConfig cfg) {
            double r2 = Math.sqrt(2.0), w = cfg.bridgeOut;
            double mine = cfg.halfThickness + (under ? -cfg.offset : cfg.offset);
            double other = cfg.halfThickness + (underOther ? -cfg.offset : cfg.offset);
            double mineIn = 2.0 * cfg.halfThickness - mine, otherIn = 2.0 * cfg.halfThickness - other;
            double a0 = w - r2 * mine - cfg.bridgeExtra, a1 = 1.0 - (w - r2 * other) + cfg.bridgeExtra;
            double f0 = Math.min(w - 0.05, 0.52 - r2 * Math.min(mineIn, otherIn)); // внутренний край спрятан в лентах
            if (a1 - a0 < 0.05) {
                return null;
            }
            BlockPos next = pos.relative(along);
            boolean swap = next.asLong() < pos.asLong();
            Vec3 va = Vec3.atLowerCornerOf(along.getNormal()), vf = Vec3.atLowerCornerOf(face.getNormal());
            Vec3 vc = va.cross(vf).scale(cfg.bridgeWidth * 0.5);
            Vec3 shift = swap ? va.scale(-1.0) : Vec3.ZERO; // начало координат - шкив с меньшим номером
            Vec3 lo = va.scale(a0).add(vf.scale(f0)).add(vc).add(shift), hi = va.scale(a1).add(vf.scale(w)).subtract(vc).add(shift);
            double e = w * r2 - mine, eo = w * r2 - other;
            return new Bridge(level, (swap ? next : pos).immutable(), (swap ? pos : next).immutable(), new AABB(lo, hi),
                    swap ? eo : e, swap ? e : eo);
        }

        /** Ход: ось вращения обеих лент («вверх» x ход верха) должна совпадать; скорость на грани - ось x нормаль. */
        @Override
        public Vec3 surfaceMotion(Player player, Vec3 localPoint, Vec3 n) {
            if (!(level.getBlockEntity(p) instanceof BeltBlockEntity a) || !(level.getBlockEntity(q) instanceof BeltBlockEntity b)) {
                return null;
            }
            double sa = Math.abs(a.getBeltMovementSpeed()), sb = Math.abs(b.getBeltMovementSpeed());
            Vec3 up = new Vec3(0.0, 1.0, 0.0);
            Vec3 wa = up.cross(Vec3.atLowerCornerOf(a.getMovementFacing().getNormal()));
            Vec3 wb = up.cross(Vec3.atLowerCornerOf(b.getMovementFacing().getNormal()));
            if (sa < 1.0E-5 || sb < 1.0E-5 || wa.dot(wb) < 0.5) {
                return null;
            }
            Vec3 t = wa.cross(n);
            double len = t.length();
            return len < 0.2 ? null : t.scale(Math.min(sa, sb) / len);
        }

        @Override
        public boolean isValid() {
            return level.getBlockState(p) == ps && level.getBlockState(q) == qs;
        }

        @Override
        public Vec3 toLocal(Vec3 world) {
            return world.subtract(origin);
        }

        @Override
        public Vec3 toWorld(Vec3 local) {
            return local.add(origin);
        }

        @Override
        public Vec3 dirToLocal(Vec3 dir) {
            return dir;
        }

        @Override
        public Vec3 dirToWorld(Vec3 dir) {
            return dir;
        }

        @Override
        public Vec3 toWorldAt(Vec3 local, float pt) {
            return toWorld(local);
        }

        @Override
        public Vec3 toLocalAt(Vec3 world, float pt) {
            return toLocal(world);
        }

        @Override
        public Vec3 lastTickMoveAt(Vec3 world) {
            return Vec3.ZERO;
        }

        @Override
        public void collectLocalBoxes(AABB localArea, Consumer<AABB> out) {
            if (box.intersects(localArea)) {
                out.accept(box);
            }
        }

        @Override
        public Object owner() {
            return this;
        }

        @Override
        public NetKey netKey() {
            return new NetKey(NET_TYPE_BRIDGE, p.asLong(), q.asLong());
        }

        @Override
        public boolean alignsHitbox() {
            return true;
        }

        /**
         * 21.12 (7): торцы вставки (вдоль линии шкивов) спрятаны в лентах: держаться за них нельзя, а край там не
         * свободный (edgeContinues). Раньше игрок на миг цеплялся за торец, и на Shift его там останавливала защита от края.
         */
        @Override
        public boolean hiddenFace(Vec3 dir) {
            return Math.abs(dir.dot(Vec3.atLowerCornerOf(q.subtract(p)))) > 0.7;
        }

        /** Сама блоков не заменяет (это делают плиты лент), но правила перехода - как у них. */
        @Override
        public boolean replacesWorldBlocks() {
            return true;
        }

        @Override
        public String debugNative(Player player) {
            return String.format("belt bridge: %.2f x %.2f x %.2f", box.getXsize(), box.getYsize(), box.getZsize());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Bridge b && b.level == level && b.p.equals(p) && b.q.equals(q);
        }

        @Override
        public int hashCode() {
            return p.hashCode() * 31 + q.hashCode();
        }
    }

    /**
     * Одна плита. Неподвижная «штука» для ядра: перевод координат точный (оси ортонормированы).
     * Равны плиты одного мира с тем же началом и длиной.
     */
    static final class Slab implements MovingSurface {
        final Level level;
        final BlockPos start;
        final BlockPos step;
        final int count;
        final Vec3 origin, ax, ay, az;
        final AABB box;
        final long builtAt;
        final BlockState startState, endState;
        /** Стыки с соседями у нижнего и верхнего конца (или null). */
        final Joint lower, upper;
        /** Вставки до соседней наклонной ленты у нижнего и верхнего конца (или null). */
        final Bridge lowerBridge, upperBridge;

        Slab(Level level, BlockPos start, BlockPos step, int count, Vec3 origin, Vec3 ax, Vec3 ay, Vec3 az, AABB box, long builtAt,
             Joint lower, Joint upper, Bridge lowerBridge, Bridge upperBridge) {
            this.lowerBridge = lowerBridge;
            this.upperBridge = upperBridge;
            this.lower = lower;
            this.upper = upper;
            this.level = level;
            this.start = start;
            this.step = step;
            this.count = count;
            this.origin = origin;
            this.ax = ax;
            this.ay = ay;
            this.az = az;
            this.box = box;
            this.builtAt = builtAt;
            this.startState = level.getBlockState(start);
            this.endState = level.getBlockState(end());
        }

        BlockPos end() {
            int i = count - 1;
            return start.offset(step.getX() * i, i, step.getZ() * i);
        }

        /** Крайние блоки цепочки на месте и не изменились (дёшево: две проверки). */
        @Override
        public boolean isValid() {
            return level.getBlockState(start) == startState && level.getBlockState(end()) == endState;
        }

        @Override
        public Vec3 toLocal(Vec3 world) {
            Vec3 d = world.subtract(origin);
            return new Vec3(d.dot(ax), d.dot(ay), d.dot(az));
        }

        @Override
        public Vec3 toWorld(Vec3 local) {
            return origin.add(ax.scale(local.x)).add(ay.scale(local.y)).add(az.scale(local.z));
        }

        @Override
        public Vec3 dirToLocal(Vec3 worldDir) {
            return new Vec3(worldDir.dot(ax), worldDir.dot(ay), worldDir.dot(az));
        }

        @Override
        public Vec3 dirToWorld(Vec3 localDir) {
            return ax.scale(localDir.x).add(ay.scale(localDir.y)).add(az.scale(localDir.z));
        }

        /** Плита неподвижна: поза на любую долю тика та же. */
        @Override
        public Vec3 toWorldAt(Vec3 local, float pt) {
            return toWorld(local);
        }

        @Override
        public Vec3 toLocalAt(Vec3 world, float pt) {
            return toLocal(world);
        }

        /** Плита неподвижна: за тик никуда не сдвинулась. */
        @Override
        public Vec3 lastTickMoveAt(Vec3 world) {
            return Vec3.ZERO;
        }

        /** Одна коробка - сама плита. */
        @Override
        public void collectLocalBoxes(AABB localArea, Consumer<AABB> out) {
            if (box.intersects(localArea)) {
                out.accept(box);
            }
        }

        @Override
        public Object owner() {
            return this;
        }

        @Override
        public NetKey netKey() {
            return new NetKey(NET_TYPE, start.asLong(), 0L);
        }

        /**
         * 21.12: ход полотна. Лента крутится вокруг оси X плиты (поперёк ленты), скорость на грани - касательная
         * к этому вращению: ось x нормаль. Сверху (нормаль +Y) - по ходу ленты, снизу - обратно, на торцах (нормаль
         * вдоль Z) - вокруг шкива, на ребре - по диагонали, на боковине (нормаль вдоль X) - ноль. Скорость и сторона -
         * у ближайшего к игроку блока ленты, как у Create (getBeltMovementSpeed, getMovementFacing).
         */
        @Override
        public Vec3 surfaceMotion(Player player, Vec3 localPoint, Vec3 localNormal) {
            int i = (int) Math.max(0L, Math.min(count - 1, Math.round(localPoint.z / Math.sqrt(2.0))));
            BlockPos pos = start.offset(step.getX() * i, i, step.getZ() * i);
            if (!(level.getBlockEntity(pos) instanceof BeltBlockEntity belt)) {
                return null;
            }
            double speed = Math.abs(belt.getBeltMovementSpeed());
            if (speed < 1.0E-5) {
                return null;
            }
            Direction f = belt.getMovementFacing();
            // куда едет верх полотна: вверх по склону (+Z плиты) или вниз (-Z)
            double sign = f.getStepX() * step.getX() + f.getStepZ() * step.getZ() >= 0 ? 1.0 : -1.0;
            // (1,0,0) x n = (0, -n.z, n.y): сверху +Z, на верхнем торце -Y, снизу -Z, на нижнем торце +Y
            Vec3 tangent = new Vec3(0.0, -localNormal.z, localNormal.y);
            double len = tangent.length();
            if (len < 0.2) {
                return null; // боковина
            }
            return tangent.scale(sign * speed / len);
        }

        /** Столкновения с плитой ведёт наша физика повёрнутым хитбоксом (как на штуках Create). */
        @Override
        public boolean alignsHitbox() {
            return true;
        }

        @Override
        public boolean replacesWorldBlocks() {
            return true;
        }

        /** Блок мира - звено этой цепочки (его ступеньки наша физика не видит). */
        @Override
        public boolean replacesWorldBlock(BlockPos pos) {
            int i = pos.getY() - start.getY();
            return i >= 0 && i < count && pos.getX() == start.getX() + step.getX() * i && pos.getZ() == start.getZ() + step.getZ() * i;
        }

        /** 21.12: точка в пределах 2 блоков от состыкованного конца (и не ближе к другому, свободному концу). */
        @Override
        public boolean nearJoint(Vec3 world) {
            if (lower == null && upper == null) {
                return false;
            }
            double z = toLocal(world).z, length = (count - 1) * Math.sqrt(2.0);
            boolean atLower = z < length * 0.5;
            if (lower != null && upper != null) {
                return Math.min(z, length - z) < 2.0;
            }
            return lower != null ? atLower && z < 2.0 : !atLower && length - z < 2.0;
        }

        @Override
        public boolean hiddenFace(Vec3 localNormal) {
            return ((upper != null || upperBridge != null) && localNormal.z > 0.7)
                    || ((lower != null || lowerBridge != null) && localNormal.z < -0.7);
        }

        /**
         * 21.12 (8, решение автора): на Shift ленту можно обойти кругом - верх, торец, низ, даже если конец свободный.
         * Держат только боковые края (X - поперёк ленты).
         */
        @Override
        public boolean edgeContinues(Vec3 dir) {
            return Math.abs(dir.x) < 0.7;
        }

        List<Bridge> bridges() {
            List<Bridge> list = new ArrayList<>(2);
            if (lowerBridge != null) {
                list.add(lowerBridge);
            }
            if (upperBridge != null) {
                list.add(upperBridge);
            }
            return list;
        }

        @Override
        public boolean hiddenJointFace(AABB bb, Vec3 normal) {
            return (lower != null && lower.hides(bb, normal)) || (upper != null && upper.hides(bb, normal));
        }

        @Override
        public void collectJointBoxes(Consumer<AABB> out) {
            if (lower != null) {
                lower.collect(out);
            }
            if (upper != null) {
                upper.collect(out);
            }
        }

        @Override
        public BlockPos jointNeighbour(BlockPos pos) {
            boolean low = lower != null && pos.equals(start), high = upper != null && pos.equals(end());
            return low ? lower.neighbour : high ? upper.neighbour : null;
        }

        /** Для F3: что за плита. */
        @Override
        public String debugNative(Player player) {
            return String.format("belt slope: %d blocks, slab %.2f x %.2f x %.2f, joints: %s, bridges: %d", count,
                    box.getXsize(), box.getYsize(), box.getZsize(),
                    lower != null && upper != null ? "both" : lower != null ? "lower" : upper != null ? "upper" : "none", bridges().size());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Slab s && s.level == level && s.start.equals(start) && s.count == count && s.step.equals(step);
        }

        @Override
        public int hashCode() {
            return start.hashCode() * 31 + count;
        }
    }
}
