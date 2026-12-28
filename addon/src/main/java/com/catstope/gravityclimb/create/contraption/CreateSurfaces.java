package com.catstope.gravityclimb.create.contraption;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.DebugLog;
import com.catstope.gravityclimb.climb.MovingSurface;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import com.catstope.gravityclimb.create.GravityClimbCreate;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * Совместимость с Create: штуки на вагонетках, подшипниках, поршнях, поезда (все они - AbstractContraptionEntity).
 * Блоки штуки хранятся внутри сущности в её локальных координатах (там они стоят ровно),
 * а в мире штука сдвинута и повёрнута. Этот класс грузится, только если Create установлен
 * (см. GravityClimbCreate), поэтому прямые ссылки на классы Create здесь безопасны.
 */
public final class CreateSurfaces {
    private CreateSurfaces() {}

    /** Тип сетевого номера для штук Create (см. MovingSurface.NetKey). */
    private static final int NET_TYPE = 1;

    /**
     * Штуки, которые сейчас есть в каждом мире (клиентском и серверном отдельно).
     * Ищем по своему списку, а не через getEntitiesOfClass: большая штука может торчать далеко
     * от точки, где «живёт» её сущность, и поиск по секциям мира её бы не нашёл.
     */
    private static final Map<Level, Set<AbstractContraptionEntity>> LOADED = new WeakHashMap<>();

    /**
     * 26.12: на каком корабле стоит сущность (null - ни на каком). Ставит SableSurfaces; без Sable кораблей нет.
     * Which ship an entity stands on (null - none). Set by SableSurfaces; without Sable there are no ships.
     */
    private static volatile Function<Entity, MovingSurface> shipOf = e -> null;

    /** Штуки на кораблях, о которых уже записали в лог. / Contraptions on ships already mentioned in the log. */
    private static final Set<AbstractContraptionEntity> LOGGED = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    /**
     * Сообщить, как узнать корабль, на котором стоит сущность (вызывает SableSurfaces).
     * Tell how to find the ship an entity stands on (called by SableSurfaces).
     */
    public static void setShipFinder(Function<Entity, MovingSurface> finder) {
        shipOf = finder;
    }

    /**
     * Штука как поверхность: обычная или стоящая на корабле (OnShip).
     * A contraption as a surface: an ordinary one or one standing on a ship (OnShip).
     */
    private static MovingSurface surface(AbstractContraptionEntity ce) {
        MovingSurface own = new CreateContraption(ce);
        MovingSurface ship = shipOf.apply(ce);
        return ship == null ? own : new OnShip(own, ship);
    }

    /**
     * Умеет ли наш шаг при /climb сам сталкивать игрока с этой штукой. Нет - только на корабле с изменённым масштабом:
     * там её оставляем за Create, иначе она стала бы призрачной.
     * Whether our /climb step can collide the player with this contraption itself. No - only on a scaled ship: there it is left
     * to Create, otherwise it would become a ghost.
     */
    public static boolean stepCanHandle(AbstractContraptionEntity ce) {
        return surface(ce).alignsHitbox();
    }

    /**
     * Подключить модуль: следить за появлением/исчезновением штук и добавить источник поверхностей.
     */
    public static void init() {
        NeoForge.EVENT_BUS.addListener(CreateSurfaces::onJoin);
        NeoForge.EVENT_BUS.addListener(CreateSurfaces::onLeave);
        MovingSurfaces.register(CreateSurfaces::find);
        MovingSurfaces.registerResolver((level, key) -> key.type() == NET_TYPE
                && level.getEntity((int) key.a()) instanceof AbstractContraptionEntity ce ? surface(ce) : null);
    }

    /**
     * Штука появилась в мире - запомнить.
     */
    private static void onJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof AbstractContraptionEntity ce) {
            synchronized (LOADED) {
                LOADED.computeIfAbsent(event.getLevel(), l -> Collections.newSetFromMap(new WeakHashMap<>())).add(ce);
            }
        }
    }

    /**
     * Штука исчезла (разобрана, выгружена) - забыть.
     */
    private static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getEntity() instanceof AbstractContraptionEntity ce) {
            synchronized (LOADED) {
                Set<AbstractContraptionEntity> set = LOADED.get(event.getLevel());
                if (set != null) {
                    set.remove(ce);
                }
            }
        }
    }

    /**
     * Источник поверхностей: все штуки, чьи границы задевают область вокруг игрока.
     * 26.12: и штуки на кораблях. Такая штука живёт далеко, в участке корабля, поэтому сравниваем там: область вокруг игрока
     * переводим в координаты корабля. Только при /climb: без него штуку на корабле ведут Create и Sable, как раньше.
     * Source of surfaces: all contraptions whose bounds touch the area around the player. Contraptions on ships too: such a one
     * lives far away, in the ship's plot, so we compare there: the area around the player is converted to the ship's coordinates.
     * Only with /climb: without it Create and Sable handle a contraption on a ship, as before.
     */
    private static void find(Player player, AABB area, Consumer<MovingSurface> out) {
        Object[] list;
        synchronized (LOADED) {
            Set<AbstractContraptionEntity> set = LOADED.get(player.level());
            if (set == null || set.isEmpty()) {
                return;
            }
            list = set.toArray();
        }
        boolean climbing = ClimbLogic.state(player).enabled;
        for (Object o : list) {
            AbstractContraptionEntity ce = (AbstractContraptionEntity) o;
            if (!ce.isAlive() || ce.getContraption() == null) {
                continue;
            }
            AABB bounds = ce.getBoundingBox().inflate(0.5);
            if (bounds.intersects(area)) {
                out.accept(new CreateContraption(ce));
                continue;
            }
            MovingSurface ship = climbing ? shipOf.apply(ce) : null;
            if (ship != null && ship.isValid() && bounds.intersects(MovingSurfaces.localBounds(ship, area))) {
                if (DebugLog.on(ce.level().isClientSide) && LOGGED.add(ce)) {
                    GravityClimbCreate.LOGGER.info("[Climb ship contraption] found: id {}, client {}, in the plot at {}, in the world at {}",
                            ce.getId(), ce.level().isClientSide, ce.position(), ship.toWorld(ce.position()));
                }
                out.accept(new OnShip(new CreateContraption(ce), ship));
            }
        }
    }

    /**
     * Одна штука Create как движущаяся поверхность.
     */
    private record CreateContraption(AbstractContraptionEntity entity) implements MovingSurface {
        /**
         * Штука жива и собрана.
         */
        @Override
        public boolean isValid() {
            return entity.isAlive() && entity.getContraption() != null;
        }

        /**
         * Мир -> координаты штуки (текущая поза).
         */
        @Override
        public Vec3 toLocal(Vec3 world) {
            return entity.toLocalVector(world, 1.0F);
        }

        /**
         * Координаты штуки -> мир (текущая поза).
         */
        @Override
        public Vec3 toWorld(Vec3 local) {
            return entity.toGlobalVector(local, 1.0F);
        }

        /**
         * Координаты штуки -> мир по позе на долю тика pt (19.12, для отрисовки игрока между тиками).
         * Поворот - как у самого Create при отрисовке (угол между прошлым и текущим тиком), сдвиг - плавно между
         * прошлой и текущей позицией штуки (Create рисует штуку тоже по ним).
         */
        @Override
        public Vec3 toWorldAt(Vec3 local, float pt) {
            Vec3 anchor = entity.getAnchorVec();
            Vec3 rotated = entity.toGlobalVector(local, pt, false).subtract(anchor);
            return rotated.add(entity.getPrevAnchorVec().lerp(anchor, pt));
        }

        /**
         * Мир -> координаты штуки по позе на долю тика pt (обратное к toWorldAt).
         */
        @Override
        public Vec3 toLocalAt(Vec3 world, float pt) {
            Vec3 anchor = entity.getAnchorVec();
            Vec3 shifted = world.subtract(entity.getPrevAnchorVec().lerp(anchor, pt)).add(anchor);
            return entity.toLocalVector(shifted, pt, false);
        }

        /**
         * Коробки коллизий блоков штуки в её координатах (так же собирает их сам Create для столкновений).
         */
        @Override
        public void collectLocalBoxes(AABB localArea, Consumer<AABB> out) {
            Contraption c = entity.getContraption();
            if (c == null) {
                return;
            }
            Map<BlockPos, StructureBlockInfo> blocks = c.getBlocks();
            BlockPos min = BlockPos.containing(localArea.minX, localArea.minY, localArea.minZ);
            BlockPos max = BlockPos.containing(localArea.maxX, localArea.maxY, localArea.maxZ);
            if ((long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1) > 4096) {
                return; // защита от огромных областей (например, повреждённая поза)
            }
            for (BlockPos p : BlockPos.betweenClosed(min, max)) {
                StructureBlockInfo info = blocks.get(p);
                if (info == null || c.isHiddenInPortal(p)) {
                    continue;
                }
                BlockState state = info.state();
                // как и сам Create при столкновениях: форма берётся по миру сущности в локальной позиции блока
                VoxelShape shape = state.getCollisionShape(entity.level(), p);
                if (shape.isEmpty()) {
                    continue;
                }
                double ox = info.pos().getX(), oy = info.pos().getY(), oz = info.pos().getZ();
                shape.forAllBoxes((x0, y0, z0, x1, y1, z1) -> {
                    AABB bb = new AABB(x0 + ox, y0 + oy, z0 + oz, x1 + ox, y1 + oy, z1 + oz);
                    if (bb.intersects(localArea)) {
                        out.accept(bb);
                    }
                });
            }
        }

        /**
         * Сама штука (по ней миксин узнаёт, что игрока на её стене возим мы).
         */
        @Override
        public Object owner() {
            return entity;
        }

        /**
         * Повёрнутый хитбокс: да. Столкновения Create получают нашу коробку, ровную относительно штуки
         * (ContraptionColliderMixin.gravityClimb$alignedBox), а нашу обрезку движения - она же (MovingSurfaces.clip).
         */
        @Override
        public boolean alignsHitbox() {
            return true;
        }

        /**
         * Сетевой номер - id сущности штуки (одинаковый на сервере и всех клиентах).
         */
        @Override
        public NetKey netKey() {
            return new NetKey(NET_TYPE, entity.getId(), 0L);
        }
    }
}
