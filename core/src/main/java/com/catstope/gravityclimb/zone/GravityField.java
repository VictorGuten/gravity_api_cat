package com.catstope.gravityclimb.zone;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.network.ClimbNetwork;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * 25.12: гравитация зон для всего, кроме игроков и мобов: предметы, стрелы, снежки, жемчуг, зелья, опыт, динамит, падающие
 * блоки, вагонетки, поплавок. Работает на обеих сторонах: сервер берёт зоны из мира, клиент - из присланного списка.
 *
 * Простыми словами: ваниль каждый тик прибавляет к скорости немного «вниз». Здесь вместо «вниз» - направление и сила зоны,
 * в которой сейчас середина сущности. Скорость при входе не меняется, поэтому стрела плавно загибается. «Земля» для такой
 * сущности - то, во что она упёрлась по направлению зоны. Сущности можно задать и свою гравитацию (setOwn): она действует
 * вне зон, внутри зоны главнее зона. Поворот лодок, вагонеток и мобов - VehicleGravity, ходьба мобов - MobGravity.
 *
 * Zone gravity for everything except players and mobs: items, arrows, snowballs, pearls, potions, experience, TNT, falling
 * blocks, minecarts, the bobber. Works on both sides: the server takes zones from the world, the client - from the list it
 * was sent.
 *
 * In plain words: every tick vanilla adds a bit of "down" to the speed. Here instead of "down" it is the direction and the
 * strength of the zone the middle of the entity is in. The speed does not change on entering, so an arrow bends smoothly.
 * The "ground" for such an entity is what it ran into in the zone's direction. An entity can also have its own gravity
 * (setOwn): it works outside zones, inside a zone the zone wins. Turning boats, minecarts and mobs - VehicleGravity, walking
 * of mobs - MobGravity.
 */
public final class GravityField {
    private GravityField() {}

    /**
     * Куда и с какой силой тянет (1 - обычная сила).
     * Where and how strongly it pulls (1 - normal strength).
     */
    public record Pull(Direction direction, double strength) {}

    /**
     * Что помнит сама сущность (реализует EntityZoneMixin).
     * What the entity itself remembers (implemented by EntityZoneMixin).
     */
    public interface Holder {
        /**
         * Действующая в этом тике гравитация: зоны, а вне зон - своя; null - обычная.
         * Gravity in effect this tick: zones, and outside zones - own; null - normal.
         */
        Pull gravityClimb$pull();

        /**
         * Своя гравитация (команда, API), без учёта зон; null - обычная. Сохраняется в файле мира.
         * Own gravity (command, API), without zones; null - normal. Saved in the world file.
         */
        Pull gravityClimb$own();

        void gravityClimb$setOwn(Pull pull);

        /**
         * «Верх» повёрнутой лодки или вагонетки (VehicleGravity); null - стоит ровно.
         * The "up" of a turned boat or minecart (VehicleGravity); null - stands straight.
         */
        Direction gravityClimb$up();

        void gravityClimb$setUp(Direction up);

        /**
         * Идёт ли сейчас ванильная физика моба в «ровных» координатах (MobGravity.local) и с каким «верхом»; null - нет.
         * Whether vanilla mob physics is now running in "straight" coordinates (MobGravity.local) and with what "up"; null -
         * no.
         */
        Direction gravityClimb$local();

        void gravityClimb$setLocal(Direction up);

        /**
         * Сервер, на время поиска пути: моб «стоит» в повёрнутой картинке мира (MobPaths). Мир об этом не узнаёт.
         * Server, during pathfinding: the mob "stands" in the turned picture of the world (MobPaths). The world does not
         * learn about it.
         */
        void gravityClimb$standIn(Vec3 position, BlockPos block, AABB box);

        /**
         * Клиент: поворот картинки и время, на которое он посчитан.
         * Client: the turn of the picture and the time it was computed for.
         */
        Turn gravityClimb$turn();
    }

    /**
     * Плавный поворот картинки сущности к её «полу» (только клиент).
     * A smooth turn of the entity's picture to its "floor" (client only).
     */
    public static final class Turn {
        private final Quaternionf now = new Quaternionf();
        private float time = Float.NaN;
    }

    /**
     * Зоны измерения. Пустой список - зон нет или клиент их ещё не получил.
     * Zones of the dimension. An empty list - no zones, or the client has not received them yet.
     */
    public static Collection<GravityZone> zones(Level level) {
        if (level == null) {
            return List.of(); // чужой мод рисует предмет без мира / another mod draws an item without a world
        }
        if (level instanceof ServerLevel server) {
            return GravityZones.of(server).all();
        }
        ClimbNetwork.ZonesS2C sent = level.isClientSide ? ClimbNetwork.clientZones : null;
        return sent != null && sent.dimension().equals(level.dimension().location()) ? sent.zones() : List.of();
    }

    /**
     * Знает ли клиент зоны своего измерения (сервер прислал список, пусть и пустой).
     * Whether the client knows the zones of its dimension (the server sent the list, even an empty one).
     */
    public static boolean known(Level level) {
        ClimbNetwork.ZonesS2C sent = ClimbNetwork.clientZones;
        return sent != null && sent.dimension().equals(level.dimension().location());
    }

    /**
     * Зона в точке или null.
     * The zone at the point, or null.
     */
    public static GravityZone at(Level level, Vec3 point) {
        Collection<GravityZone> all = zones(level);
        return all.isEmpty() ? null : GravityZones.pick(all, point);
    }

    /**
     * Куда падает блок, стоящий в pos (вне зон - вниз).
     * Where a block standing at pos falls (outside zones - down).
     */
    public static Direction blockFall(Level level, BlockPos pos) {
        GravityZone z = at(level, Vec3.atCenterOf(pos));
        return z == null ? Direction.DOWN : z.direction();
    }

    /**
     * Умеет ли сущность жить с другой гравитацией. Игроки - отдельно (GravityLogic); какие мобы - MobGravity.supports.
     * Whether an entity can live with another gravity. Players are separate (GravityLogic); which mobs -
     * MobGravity.supports.
     */
    public static boolean supports(Entity e) {
        return !(e instanceof LivingEntity living) || MobGravity.supports(living);
    }

    /**
     * Гравитация, действующая на сущность в этом тике: зоны, а вне зон - своя; null - обычная.
     * Gravity acting on the entity this tick: zones, and outside zones - own; null - normal.
     */
    public static Pull of(Entity e) {
        return supports(e) ? ((Holder) e).gravityClimb$pull() : null;
    }

    /**
     * Своя гравитация сущности, без учёта зон (null - обычная).
     * The entity's own gravity, without zones (null - normal).
     */
    public static Pull own(Entity e) {
        return supports(e) ? ((Holder) e).gravityClimb$own() : null;
    }

    /**
     * Сервер: задать сущности свою гравитацию и разослать тем, кто её видит.
     * Server: give the entity its own gravity and send it to those who see it.
     */
    public static void setOwn(Entity e, Direction direction, double strength) {
        if (!supports(e) || !Double.isFinite(strength)) {
            return;
        }
        double k = Math.max(GravityLogic.MIN_STRENGTH, Math.min(GravityLogic.MAX_STRENGTH, strength));
        boolean normal = direction == Direction.DOWN && Math.abs(k - 1.0) < 1.0E-6;
        ((Holder) e).gravityClimb$setOwn(normal ? null : new Pull(direction, k));
        e.hasImpulse = true;
        if (!e.level().isClientSide) {
            ClimbNetwork.sendPull(e);
        }
    }

    /**
     * Клиент: поворот картинки от обычного «низа» к действующему, плавно (четверть оборота примерно за треть секунды).
     * null - поворачивать не надо. Только что появившаяся сущность сразу повёрнута правильно.
     * Client: the turn of the picture from the normal "down" to the one in effect, smooth (a quarter turn in about a third
     * of a second). null - no turn needed. An entity that has just appeared is turned right at once.
     */
    public static Quaternionf renderTurn(Entity e, float partialTick) {
        Direction g = sideways(e);
        return renderTurn(e, g == null ? Direction.UP : g.getOpposite(), partialTick);
    }

    /**
     * То же для заданного «верха» (у лодок и вагонеток он свой).
     * The same for a given "up" (boats and minecarts have their own).
     */
    public static Quaternionf renderTurn(Entity e, Direction up, float partialTick) {
        Turn t = ((Holder) e).gravityClimb$turn();
        Quaternionf goal = VehicleGravity.frame(up);
        float time = e.tickCount + partialTick;
        if (Float.isNaN(t.time) || time - t.time > 40.0F) {
            t.now.set(goal);
        } else if (time > t.time) {
            t.now.slerp(goal, 1.0F - (float) Math.exp(-0.45F * (time - t.time)));
        }
        t.time = time;
        if (Math.abs(t.now.dot(goal)) > 0.99999F) {
            t.now.set(goal);
        }
        return up == Direction.UP && t.now.equals(goal) ? null : t.now;
    }

    /**
     * Куда тянет сущность, если НЕ вниз; null - вниз, работает ваниль.
     * Where the entity is pulled if NOT down; null - down, vanilla works.
     */
    public static Direction sideways(Entity e) {
        Pull z = of(e);
        return z == null || z.direction() == Direction.DOWN ? null : z.direction();
    }

    public static Vec3 vec(Direction d) {
        return new Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    /**
     * Ванильное «умножить скорость на (вбок, вверх, вбок)»: трение и отскок. В зоне «вверх» - ось её гравитации.
     * Отскок (отрицательный множитель) - только если сущность ещё движется к своему «полу».
     * Vanilla's "multiply the speed by (sideways, up, sideways)": friction and bounce. In a zone "up" is the axis of its
     * gravity. A bounce (a negative multiplier) - only if the entity is still moving towards its "floor".
     */
    public static Vec3 multiply(Entity e, Vec3 v, double across, double along) {
        Direction g = sideways(e);
        if (g == null) {
            return v.multiply(across, along, across);
        }
        Vec3 down = vec(g);
        double speed = v.dot(down);
        Vec3 rest = v.subtract(down.scale(speed)).scale(across);
        double k = along < 0.0 && speed <= 0.0 ? 1.0 : along;
        return rest.add(down.scale(speed * k));
    }

    /**
     * Блок под сущностью по её гравитации: на offset глубже её грани.
     * The block under the entity by its gravity: offset deeper than its face.
     */
    public static BlockPos blockUnder(Entity e, Direction g, double offset) {
        AABB b = e.getBoundingBox();
        double half = (g.getAxis() == Direction.Axis.X ? b.getXsize() : g.getAxis() == Direction.Axis.Y ? b.getYsize() : b.getZsize()) * 0.5;
        return BlockPos.containing(b.getCenter().add(vec(g).scale(half + offset)));
    }

    // ------------------------------------------------------------------------------------------
    // свой игрок на клиенте: вход и выход из зоны без ожидания сервера
    // the local player on the client: entering and leaving a zone without waiting for the server

    /**
     * Клиент, каждый тик своего игрока: тот же расчёт, что на сервере (GravityZones.tick).
     * Client, every tick of the local player: the same computation as on the server (GravityZones.tick).
     */
    public static void clientTick(Player p) {
        if (known(p.level())) {
            GravityLogic.applyZone(p, GravityZones.pickFor(p, zones(p.level())));
        }
    }

    /**
     * Клиент получил от сервера свою (без зоны) гравитацию.
     * The client received from the server the own (zone-free) gravity.
     */
    public static void clientOwn(Player p, Direction own, double ownStrength, Direction acting) {
        ClimbState s = ClimbLogic.state(p);
        if (!known(p.level())) {
            GravityLogic.setGravity(p, acting);
        } else if (s.zone == null) {
            GravityLogic.setGravity(p, own);
        } else {
            // в зоне: направление считает clientTick, своя понадобится на выходе
            // in a zone: clientTick computes the direction, the own one will be needed on leaving
            s.ownGravity = own;
            s.gravityStrength = ownStrength;
        }
    }

    /**
     * Клиент вошёл в мир прямо внутри зоны: считать, что он уже в ней, и не ронять его со стены.
     * The client entered the world right inside a zone: consider him already in it and do not drop him from the wall.
     */
    public static void clientAdopt(Player p, Direction own, double ownStrength) {
        ClimbState s = ClimbLogic.state(p);
        s.zone = null;
        GravityZone z = known(p.level()) ? GravityZones.pickFor(p, zones(p.level())) : null;
        if (z != null && z.direction() == s.gravity) {
            s.zone = z.name();
            s.zoneStrength = Double.NaN;
            s.ownGravity = own;
            s.gravityStrength = ownStrength;
        }
    }
}
