package com.catstope.gravityclimb.create.sable;

import com.catstope.gravityclimb.climb.DebugLog;
import com.catstope.gravityclimb.create.GravityClimbCreate;
import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.GravityZone;
import com.catstope.gravityclimb.zone.GravityZones;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePostPhysicsTickEvent;
import dev.ryanhcode.sable.neoforge.event.ForgeSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * 27.12 (0.9.30): зона гравитации в мире тянет сам корабль Aeronautics (решение автора: и корабль, и всех на нём).
 * Простыми словами: перед каждым шагом физики Sable смотрим, в какой зоне центр масс корабля, и толкаем его: масса * (тяга зоны -
 * обычная тяга вниз) * время шага. Обычное притяжение гасится, остаётся тяга зоны. Вращение, столкновения, шары и винты считает сам Sable.
 * (0.9.31) Толчок делим: часть до шага (ShipConfig.before), остальное после. Sable тянет вниз понемногу внутри шага, а один толчок в начале
 * подбрасывал корабль: в слабой зоне он дрожал на полу, а при силе 0 всплывал. Лежащему в слабой зоне вторую часть не даём (rests).
 * Только сервер: корабли двигает он, клиент видит готовое движение. Игроков, мобов и предметы на корабле зона тянет сама (ядро).
 * Метод физики берём из открытого события Sable. Если в другой версии Sable чего-то нет - пишем в лог и больше не толкаем.
 * Класс грузится, только если Sable установлен (GravityClimbCreate).
 *
 * A gravity zone in the world pulls the Aeronautics ship itself (the author's decision: both the ship and everyone on it).
 * In simple words: before each physics step of Sable we look which zone the ship's centre of mass is in and push it: mass * (the zone's
 * pull - the ordinary pull down) * the step time. The ordinary gravity is cancelled, the zone's pull remains. Turning, collisions,
 * balloons and propellers are computed by Sable itself. Server only: it moves the ships, the client sees the finished movement. Players,
 * mobs and items on a ship are pulled by the zone itself (the core). The push is split: a part before the step (ShipConfig.before), the rest
 * after it. Sable pulls down little by little inside the step, and a single push at its start tossed the ship: in a weak zone it shook on the
 * floor, and at strength 0 it floated up. A ship lying in a weak zone does not get the second part (rests). The moment comes from Sable's public event. If another version of
 * Sable lacks something, we write to the log and push no more. Loaded only if Sable is installed (GravityClimbCreate).
 */
final class ShipZones {
    private ShipZones() {}

    /** Что-то не сработало (другая версия Sable) - больше не толкаем. / Something failed (another Sable version) - push no more. */
    private static boolean broken;
    /** Закрытое поле Sable с движком физики. / Sable's private field with the physics engine. */
    private static Field pipelineField;
    /** В какой зоне корабль был на прошлом шаге: только для записи в лог. / The zone the ship was in at the last step: only for the log. */
    private static final Map<SubLevel, String> LAST = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Корабль, который ждёт второй части толчка. expected - какой будет его скорость после шага, если ничто не мешает; weak - слабая зона вниз.
     * A ship waiting for the second part of the push. expected - its speed after the step if nothing gets in the way; weak - a weak zone down.
     */
    private record Pending(ServerSubLevel ship, ServerLevel level, Vec3 rest, Vec3 expected, double fall, boolean weak,
                           double seconds) {}

    /** По одному списку на физику каждого мира. / One list per the physics of each world. */
    private static final Map<SubLevelPhysicsSystem, List<Pending>> WAITING = new IdentityHashMap<>();

    static void init() {
        NeoForge.EVENT_BUS.addListener(ShipZones::beforePhysics);
        NeoForge.EVENT_BUS.addListener(ShipZones::afterPhysics);
    }

    /** Sable сейчас посчитает шаг физики одного мира. / Sable is about to compute a physics step of one world. */
    private static void beforePhysics(ForgeSablePrePhysicsTickEvent event) {
        if (broken) {
            return;
        }
        try {
            SubLevelPhysicsSystem system = event.getPhysicsSystem();
            WAITING.remove(system);
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            for (ServerLevel level : server.getAllLevels()) {
                if (SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer ships && ships.physicsSystem() == system) {
                    pushAll(level, ships, system, event.getTimeStep());
                    return;
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
        }
    }

    /** Шаг физики посчитан: вторая часть толчка. / The physics step is done: the second part of the push. */
    private static void afterPhysics(ForgeSablePostPhysicsTickEvent event) {
        if (broken) {
            return;
        }
        try {
            SubLevelPhysicsSystem system = event.getPhysicsSystem();
            List<Pending> list = WAITING.remove(system);
            if (list == null) {
                return;
            }
            PhysicsPipeline engine = engine(system);
            for (Pending w : list) {
                if (w.ship.isRemoved()) {
                    continue;
                }
                boolean lies = w.weak && rests(engine, w);
                measure(engine, w, lies);
                if (!lies) {
                    apply(engine, w.ship, w.rest);
                }
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            fail(e);
        }
    }

    /** Когда о корабле писали в лог. / When a ship was last mentioned in the log. */
    private static final Map<SubLevel, Long> MEASURED = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * 27.12 (0.9.32), замер для отладки, раз в секунду и только с подробным логом (настройки, правила мира): высота, скорость и лишнее ускорение - насколько корабль за шаг разогнался иначе, чем
     * мы рассчитали (в полёте должно быть около 0).
     * A debug measurement, once a second and only with the detailed log on (settings, world rules): the height, the speed and the extra acceleration - how differently from our computation the ship sped
     * up in a step (in flight it must be about 0).
     */
    private static void measure(PhysicsPipeline engine, Pending w, boolean lies) {
        if (!DebugLog.on(false)) {
            return;
        }
        long now = w.level.getGameTime();
        Long was = MEASURED.get(w.ship);
        if (was != null && now - was < 20L && now >= was) {
            return;
        }
        MEASURED.put(w.ship, now);
        Vector3d v = engine.getLinearVelocity(w.ship, new Vector3d());
        double inv = 1.0 / w.seconds;
        GravityClimbCreate.LOGGER.info("[Climb ship zone] measure {}: height {}, speed {}, extra {}, step {} s, lies {}", w.ship.getUniqueId(),
                String.format("%.4f", w.ship.logicalPose().position().y()), String.format("%.4f %.4f %.4f", v.x, v.y, v.z),
                String.format("%.4f %.4f %.4f", (v.x - w.expected.x) * inv, (v.y - w.expected.y) * inv, (v.z - w.expected.z) * inv),
                String.format("%.5f", w.seconds), lies);
    }

    private static void fail(Throwable e) {
        broken = true;
        WAITING.clear();
        GravityClimbCreate.LOGGER.warn("Gravity Climb: gravity zones cannot pull Sable ships, turned off until restart", e);
    }

    /**
     * Лежит ли корабль: после шага он падает медленнее, чем должен, и рядом есть на что опереться. Одной скорости мало: шары держат корабль
     * в воздухе точно так же, как пол.
     * Whether the ship is lying on something: after the step it falls slower than it should, and there is something to rest on nearby. The
     * speed alone is not enough: balloons hold a ship in the air exactly as a floor does.
     */
    private static boolean rests(PhysicsPipeline engine, Pending w) {
        Vector3d v = engine.getLinearVelocity(w.ship, new Vector3d());
        return v.y - w.expected.y > 0.1 * w.fall + 0.02 * Math.abs(w.expected.y) && touchesSomething(w.level, w.ship);
    }

    /** Есть ли у самых границ корабля блоки мира или другой корабль. / Whether there are world blocks or another ship right at the ship's bounds. */
    private static boolean touchesSomething(ServerLevel level, ServerSubLevel ship) {
        BoundingBox3dc b = ship.boundingBox();
        double e = 0.1;
        AABB box = new AABB(b.minX() - e, b.minY() - e, b.minZ() - e, b.maxX() + e, b.maxY() + e, b.maxZ() + e);
        if (SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer ships) {
            for (SubLevel other : ships.queryIntersecting(new BoundingBox3d(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ))) {
                if (other != ship && !other.isRemoved()) {
                    return true;
                }
            }
        }
        // границы ровные по миру: у наклонённого корабля они больше его самого, для этой проверки не страшно
        // the bounds are straight along the world: for a tilted ship they are larger than the ship itself, which is fine for this check
        for (VoxelShape shape : level.getBlockCollisions(null, box)) {
            if (!shape.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void pushAll(ServerLevel level, ServerSubLevelContainer ships, SubLevelPhysicsSystem system, double seconds)
            throws ReflectiveOperationException {
        Collection<GravityZone> zones = GravityZones.of(level).all();
        ShipConfig cfg = ShipConfig.get();
        if (zones.isEmpty() || !cfg.enabled || !(seconds > 0.0)) {
            return;
        }
        PhysicsPipeline engine = null;
        Set<SubLevel> done = Collections.newSetFromMap(new IdentityHashMap<>());
        for (GravityZone near : zones) {
            AABB b = near.box();
            for (SubLevel found : ships.queryIntersecting(new BoundingBox3d(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ))) {
                if (!(found instanceof ServerSubLevel ship) || ship.isRemoved() || !done.add(ship)) {
                    continue;
                }
                Vec3 centre = centreOfMass(ship);
                double mass = ship.getMassTracker().getMass();
                // нет центра масс или массы - корабль ещё не готов / no centre of mass or no mass - the ship is not ready yet
                GravityZone zone = centre == null || !(mass > 0.0) || !Double.isFinite(mass) ? null : GravityField.at(level, centre);
                note(ship, zone, centre, mass);
                Vec3 push = zone == null ? Vec3.ZERO : push(zone, mass, seconds, cfg);
                if (push.lengthSqr() < 1.0E-18) {
                    continue; // вне зон или зона как обычное притяжение / outside zones or the zone equals ordinary gravity
                }
                if (engine == null) {
                    engine = engine(system);
                }
                Vec3 first = push.scale(cfg.before), rest = push.subtract(first);
                if (cfg.before < 1.0) {
                    double fall = cfg.gravity * seconds; // столько скорости вниз Sable прибавит за шаг / the speed down Sable adds in a step
                    Vector3d v = engine.getLinearVelocity(ship, new Vector3d());
                    // Sable тормозит корабль о воздух, но тормозит и половину нашего толчка, и свою тягу, пока они ещё не погасили друг друга.
                    // Из-за этого при силе 0 корабль понемногу уходил вверх. Возвращаем отнятое во второй части
                    // Sable slows the ship down by air drag, but it also slows a part of our push and its own pull while they have not cancelled each
                    // other yet. Because of this at strength 0 the ship slowly went up. What was taken away is returned in the second part
                    Vec3 half = first.scale(1.0 / mass).add(0.0, -fall, 0.0);
                    double slow = cfg.drag * seconds;
                    rest = rest.add(half.scale(slow * mass));
                    Vec3 expected = new Vec3(v.x, v.y, v.z).add(half).scale(1.0 / (1.0 + slow));
                    boolean weak = zone.direction() == Direction.DOWN && zone.strength() < 1.0;
                    WAITING.computeIfAbsent(system, s -> new ArrayList<>()).add(new Pending(ship, level, rest, expected, fall, weak, seconds));
                }
                apply(engine, ship, first);
            }
        }
    }

    /**
     * Толчок за один шаг, в осях мира: масса * (тяга зоны - обычная) * время. Сила зоны 1 - как обычное притяжение.
     * The push for one step, along the world axes: mass * (the zone's pull - the ordinary one) * time. Zone strength 1 is ordinary gravity.
     */
    static Vec3 push(GravityZone zone, double mass, double seconds, ShipConfig cfg) {
        Vec3 pull = GravityField.vec(zone.direction()).scale(zone.strength());
        return pull.add(0.0, 1.0, 0.0).scale(cfg.gravity * cfg.force * mass * seconds);
    }

    /**
     * Центр масс корабля в мире или null. Если он почему-то вышел далеко за корабль, берём середину корабля.
     * The ship's centre of mass in the world, or null. If it somehow got far outside the ship, the middle of the ship is taken.
     */
    private static Vec3 centreOfMass(ServerSubLevel ship) {
        Vector3dc c = ship.getMassTracker().getCenterOfMass();
        if (c == null) {
            return null;
        }
        Vec3 world = ship.logicalPose().transformPosition(new Vec3(c.x(), c.y(), c.z()));
        BoundingBox3dc b = ship.boundingBox();
        AABB around = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
        return around.inflate(1.0).contains(world) ? world : around.getCenter();
    }

    /**
     * Толкнуть корабль целиком, без вращения. Метод ждёт толчок в координатах корабля: поворачиваем его под наклон корабля.
     * Push the whole ship without turning it. The method expects the push in the ship's coordinates: it is turned to match the ship's tilt.
     */
    private static void apply(PhysicsPipeline engine, ServerSubLevel ship, Vec3 push) {
        Vector3d local = ship.logicalPose().orientation().transformInverse(new Vector3d(push.x, push.y, push.z));
        if (local.isFinite()) {
            engine.applyLinearAndAngularImpulse(ship, local, new Vector3d(), true);
        }
    }

    private static PhysicsPipeline engine(SubLevelPhysicsSystem system) throws ReflectiveOperationException {
        if (pipelineField == null) {
            Field f = SubLevelPhysicsSystem.class.getDeclaredField("pipeline");
            f.setAccessible(true);
            pipelineField = f;
        }
        return (PhysicsPipeline) pipelineField.get(system);
    }

    /** Одна строка в лог, когда корабль вошёл в зону или вышел. / One log line when a ship enters or leaves a zone. */
    private static void note(SubLevel ship, GravityZone zone, Vec3 centre, double mass) {
        String now = zone == null ? "" : zone.name();
        String was = LAST.put(ship, now);
        if (!now.equals(was == null ? "" : was) && DebugLog.on(false)) {
            GravityClimbCreate.LOGGER.info("[Climb ship zone] ship {}: zone '{}' -> '{}', centre {}, mass {}", ship.getUniqueId(),
                    was == null ? "" : was, now, centre, String.format("%.2f", mass));
        }
    }

    /**
     * Настройки, файл config/gravity_climb_ships.json. Перечитывается во время игры, пересборка не нужна.
     *  enabled - тянут ли зоны корабли;
     *  gravity - обычное притяжение Sable, м/с2 (у него 11; если датапак его поменял - поставить то же число);
     *  force   - множитель толчка: 1 - по расчёту, 0.5 - вдвое слабее;
     *  before  - какая доля толчка даётся до шага физики. При силе зоны 0 корабль должен висеть: всплывает - уменьшить, тонет - увеличить.
     *  drag    - сопротивление воздуха Sable (universal_drag, по умолчанию 0.09); если датапак его поменял - поставить то же число.
     * Settings, the file config/gravity_climb_ships.json. Re-read while the game runs, no rebuild is needed.
     *  enabled - whether zones pull ships;
     *  gravity - Sable's ordinary gravity, m/s2 (11 by default; if a datapack changed it - put the same number);
     *  force   - the push multiplier: 1 - as computed, 0.5 - half as strong;
     *  before  - what share of the push is given before the physics step. At zone strength 0 a ship must hang: floats up - decrease, sinks -
     *            increase;
     *  drag    - Sable's air drag (universal_drag, 0.09 by default); if a datapack changed it - put the same number.
     */
    static final class ShipConfig {
        boolean enabled = true;
        double gravity = 11.0;
        double force = 1.0;
        double before = 0.5; // подобрано автором в игре 27.12 / chosen by the author in the game
        double drag = 0.09;

        private JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("enabled", enabled);
            o.addProperty("gravity", gravity);
            o.addProperty("force", force);
            o.addProperty("before", before);
            o.addProperty("drag", drag);
            return o;
        }

        private static void write(Path file, ShipConfig c) throws java.io.IOException {
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(c.toJson()));
        }

        private static ShipConfig current = new ShipConfig();
        private static long stamp = Long.MIN_VALUE;
        private static long checkedAt = Long.MIN_VALUE;

        static ShipConfig get() {
            long now = System.currentTimeMillis();
            if (checkedAt != Long.MIN_VALUE && now - checkedAt < 1000L) {
                return current;
            }
            checkedAt = now;
            Path file = FMLPaths.CONFIGDIR.get().resolve("gravity_climb_ships.json");
            try {
                if (!Files.exists(file)) {
                    write(file, current);
                }
                long time = Files.getLastModifiedTime(file).toMillis();
                if (time != stamp) {
                    stamp = time; // ошибку в файле сообщаем один раз, до следующей правки / an error is reported once, until the next edit
                    JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                    ShipConfig c = new ShipConfig();
                    if (o.has("enabled")) c.enabled = o.get("enabled").getAsBoolean();
                    if (o.has("gravity")) c.gravity = Math.clamp(o.get("gravity").getAsDouble(), 0.0, 100.0);
                    if (o.has("force")) c.force = Math.clamp(o.get("force").getAsDouble(), 0.0, 5.0);
                    if (o.has("before")) c.before = Math.clamp(o.get("before").getAsDouble(), 0.0, 1.0);
                    if (o.has("drag")) c.drag = Math.clamp(o.get("drag").getAsDouble(), 0.0, 10.0);
                    current = c;
                    if (!o.has("before") || !o.has("drag")) {
                        // файл от прошлой версии: дописать новые настройки / a file from a previous version: add the new settings
                        write(file, c);
                        stamp = Files.getLastModifiedTime(file).toMillis();
                    }
                    GravityClimbCreate.LOGGER.info("Gravity Climb: ship zone config loaded (enabled {}, gravity {}, force {}, before {}, drag {})",
                            c.enabled, c.gravity, c.force, c.before, c.drag);
                }
            } catch (Exception e) {
                GravityClimbCreate.LOGGER.warn("Gravity Climb: cannot read config/gravity_climb_ships.json, keeping previous values: {}",
                        e.toString());
            }
            return current;
        }
    }
}
