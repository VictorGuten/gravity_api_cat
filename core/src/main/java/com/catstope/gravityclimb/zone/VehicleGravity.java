package com.catstope.gravityclimb.zone;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.network.ClimbNetwork;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 25.12: лодка, вагонетка и моб со своим «низом».
 *
 * Простыми словами: у них, как у игрока, есть «верх» - одна из 6 осей. Позиция - середина днища, хитбокс вытянут от неё вдоль
 * «верха». Поворот (yaw), место пассажира и вёсла считаются как в ванилле - «как будто стоим ровно» - и поворачиваются в мир
 * одной и той же рамкой frame(верх). Пассажир-игрок берёт ту же рамку, поэтому сидит и смотрит ровно относительно лодки.
 *
 * A boat, a minecart and a mob with their own "down".
 *
 * In plain words: like the player, they have an "up" - one of the 6 axes. The position is the middle of the bottom, the
 * hitbox is stretched from it along "up". The turn (yaw), the passenger's place and the paddles are computed as in vanilla -
 * "as if standing straight" - and turned to the world by the very same frame(up). A player passenger takes the same frame,
 * so he sits and looks straight relative to the boat.
 */
public final class VehicleGravity {
    private VehicleGravity() {}

    public static boolean isVehicle(Entity e) {
        return e instanceof Boat || e instanceof AbstractMinecart;
    }

    /**
     * Кто умеет поворачиваться целиком: лодки, вагонетки и наземные мобы.
     * Who can turn as a whole: boats, minecarts and ground mobs.
     */
    public static boolean turns(Entity e) {
        return isVehicle(e) || (e instanceof LivingEntity living && MobGravity.supports(living));
    }

    /**
     * «Верх» повёрнутой лодки или вагонетки; null - стоит ровно (или это не они).
     * The "up" of a turned boat or minecart; null - stands straight (or it is not one of them).
     */
    public static Direction up(Entity e) {
        return turns(e) ? ((GravityField.Holder) e).gravityClimb$up() : null;
    }

    /**
     * Рамка: куда в мире смотрят «ровные» оси, если «верх» - up. Для каждой стороны всегда одна и та же.
     * The frame: where the "straight" axes point in the world if "up" is up. Always the same one for each side.
     */
    public static Quaternionf frame(Direction up) {
        return switch (up) {
            case UP -> new Quaternionf();
            case DOWN -> new Quaternionf().rotationX((float) Math.PI);
            default -> new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, up.getStepX(), up.getStepY(), up.getStepZ());
        };
    }

    /**
     * Та же рамка таблицей из -1, 0, 1: куда смотрят «ровные» X, Y и Z. Без ошибок округления - для физики.
     * The same frame as a table of -1, 0, 1: where the "straight" X, Y and Z point. Without rounding errors - for physics.
     */
    private static final Vec3[][] AXES = new Vec3[6][];

    static {
        for (Direction up : Direction.values()) {
            Quaternionf q = frame(up);
            AXES[up.get3DDataValue()] = new Vec3[] {axis(q, 1, 0, 0), axis(q, 0, 1, 0), axis(q, 0, 0, 1)};
        }
    }

    private static Vec3 axis(Quaternionf q, float x, float y, float z) {
        Vector3f v = q.transform(new Vector3f(x, y, z));
        return new Vec3(Math.round(v.x), Math.round(v.y), Math.round(v.z));
    }

    /**
     * Повернуть «ровный» вектор в мир.
     * Turn a "straight" vector to the world.
     */
    public static Vec3 turn(Direction up, Vec3 v) {
        Vec3[] a = AXES[up.get3DDataValue()];
        return a[0].scale(v.x).add(a[1].scale(v.y)).add(a[2].scale(v.z));
    }

    /**
     * Обратно: вектор мира - в «ровные» координаты.
     * Back: a world vector to "straight" coordinates.
     */
    public static Vec3 unturn(Direction up, Vec3 v) {
        Vec3[] a = AXES[up.get3DDataValue()];
        return new Vec3(v.dot(a[0]), v.dot(a[1]), v.dot(a[2]));
    }

    // ------------------------------------------------------------------------------------------
    // поворот
    // turning

    /**
     * Кто решает: сервер, а если лодкой управляет игрок - ещё и его клиент (без задержки). Остальные клиенты берут «верх»
     * из пакета (receive): сами они ошибались - у стоящей на стене и ещё не повёрнутой лодки середина лежит ровно на границе зоны.
     * Начало тика: повернуть к своей гравитации. На рельсах вагонетка всегда стоит ровно.
     * Who decides: the server, and if a player drives the boat - his client too (without delay). Other clients take "up"
     * from the packet (receive): on their own they made mistakes - for a boat standing on a wall and not turned yet the
     * middle lies exactly on the zone border. Start of a tick: turn to its gravity. On rails a minecart always stands
     * straight.
     */
    public static void tick(Entity e) {
        if (e.level().isClientSide && (!e.isControlledByLocalInstance() || !GravityField.known(e.level()))) {
            // не водитель, или сервер ещё не прислал зоны (вход в мир)
            // not the driver, or the server has not sent the zones yet (entering the world)
            return;
        }
        if (e.isPassenger()) {
            // моб в лодке или верхом - повёрнут так же, как то, на чём сидит
            // a mob in a boat or riding is turned the same way as what it sits on
            Direction seat = up(e.getVehicle());
            if (seat != up(e)) {
                set(e, seat == null ? Direction.UP : seat, e.position());
            }
            return;
        }
        Direction g = GravityField.sideways(e);
        if (!e.level().isClientSide && e.tickCount % 20 == 0 && (isVehicle(e) || e.isVehicle()) && (up(e) != null || GravityField.of(e) != null)) {
            ClimbNetwork.sendPull(e); // на случай, если клиент-водитель повернул её иначе / in case the driving client turned it differently
        }
        Direction want = g == null || (e instanceof AbstractMinecart && onRail(e)) ? Direction.UP : g.getOpposite();
        Direction now = up(e) == null ? Direction.UP : up(e);
        if (want == now) {
            return;
        }
        if (!e.isControlledByLocalInstance()) {
            // позицию присылает тот, кто управляет: у него хитбокс уже повёрнут
            // the position is sent by the one who drives: his hitbox is already turned
            set(e, want, e.position());
            return;
        }
        if (e.tickCount <= 1 && fits(e, want, e.position())) {
            // только что появилась или загружена: позиция уже для этого «верха»
            // has just appeared or been loaded: the position is already for this "up"
            set(e, want, e.position());
            return;
        }
        // вокруг середины; стояла на полу - приподнять, иначе ставшее высоким днище оказалось бы в полу
        // around the middle; it stood on the floor - lift it, otherwise the bottom, now tall, would end up in the floor
        double lift = Math.abs(e.getBbWidth() - e.getBbHeight()) * 0.5 + 1.0E-3;
        Vec3 feet = e.getBoundingBox().getCenter().subtract(GravityField.vec(want).scale(e.getBbHeight() * 0.5));
        for (double out : new double[] {0.0, lift}) {
            // out - отодвинуть от нового «пола»: высокий моб у стены иначе не поместится
            // out - move away from the new "floor": a tall mob at a wall would not fit otherwise
            for (double k : new double[] {lift, 0.0, -lift}) {
                Vec3 at = feet.add(GravityField.vec(now).scale(k)).add(GravityField.vec(want).scale(out));
                if (fits(e, want, at)) {
                    set(e, want, at);
                    return;
                }
            }
        }
        // места нет - остаёмся как были, попробуем в следующем тике
        // no room - stay as we were and try again next tick
    }

    private static boolean onRail(Entity e) {
        BlockPos pos = BlockPos.containing(e.position());
        BlockState below = e.level().getBlockState(pos.below());
        return below.is(BlockTags.RAILS) || BaseRailBlock.isRail(e.level().getBlockState(pos));
    }

    private static AABB box(Entity e, Direction up, Vec3 feet) {
        return ClimbLogic.orientedBox(feet, up, e.getBbWidth(), e.getBbHeight());
    }

    private static boolean fits(Entity e, Direction up, Vec3 feet) {
        return e.level().noCollision(e, box(e, up, feet).deflate(1.0E-6));
    }

    private static void set(Entity e, Direction up, Vec3 feet) {
        Vec3 d = feet.subtract(e.position());
        ((GravityField.Holder) e).gravityClimb$setUp(up == Direction.UP ? null : up);
        e.resetFallDistance();
        e.setPos(feet); // заодно перестраивает хитбокс / rebuilds the hitbox as well
        e.xo += d.x;
        e.yo += d.y;
        e.zo += d.z;
        e.xOld += d.x;
        e.yOld += d.y;
        e.zOld += d.z;
        if (!e.level().isClientSide) {
            ClimbNetwork.sendPull(e);
        }
    }

    /**
     * Клиент: сервер прислал «верх» лодки или вагонетки. Свою лодку водитель поворачивает сам, кроме первого пакета (first):
     * при входе в мир игрок уже сидит в лодке, а клиент только что создал её ровной.
     * Client: the server sent the "up" of a boat or minecart. The driver turns his own boat himself, except for the first
     * packet (first): on entering the world the player already sits in the boat, and the client has just created it
     * straight.
     */
    public static void receive(Entity e, Direction up, boolean first) {
        Direction now = up(e) == null ? Direction.UP : up(e);
        if (turns(e) && up != now && (first || !e.isControlledByLocalInstance())) {
            set(e, up, e.position());
        }
    }

    /**
     * Середина повёрнутой лодки на этот кадр - там берём освещение (над днищем «вверх по миру» - уже внутри стены).
     * The middle of a turned boat for this frame - the light is taken there (above the bottom "up the world" is already
     * inside the wall).
     */
    public static Vec3 lightPoint(Entity e, Direction up, float partialTick) {
        return e.getPosition(partialTick).add(GravityField.vec(up).scale(e.getBbHeight() * 0.5));
    }

    /**
     * Игрок ставит лодку: сразу повернуть её к гравитации зоны в этом месте и по взгляду игрока.
     * A player places a boat: turn it at once to the zone gravity at this place and along the player's look.
     */
    public static void place(Boat boat, Player player) {
        Vec3 at = boat.position();
        // сама точка - на грани блока
        // the point itself is on the block's face
        Vec3 near = at.add(player.getEyePosition().subtract(at).normalize().scale(0.3));
        GravityZone z = GravityField.at(boat.level(), near);
        Direction up = z == null ? Direction.UP : z.direction().getOpposite();
        Vec3 look = player.getLookAngle();
        Vector3f local = frame(up).conjugate().transform(new Vector3f((float) look.x, (float) look.y, (float) look.z));
        if (up != Direction.UP || ClimbLogic.localToWorld(player, 0.0, 1.0, 0.0) != null) {
            boat.setYRot((float) (Mth.atan2(-local.x, local.z) * Mth.RAD_TO_DEG));
            boat.yRotO = boat.getYRot();
        }
        if (up == Direction.UP) {
            return;
        }
        if (!fits(boat, up, at)) {
            // кликнул по полу или боковой стене зоны - отодвинуть от неё
            // clicked the floor or a side wall of the zone - move away from it
            double push = boat.getBbWidth() * 0.5 + 1.0E-3;
            for (Direction d : Direction.values()) {
                Vec3 moved = at.add(GravityField.vec(d).scale(push));
                if (fits(boat, up, moved)) {
                    at = moved;
                    break;
                }
            }
        }
        set(boat, up, at);
    }

    // ------------------------------------------------------------------------------------------
    // лодка на «полу»
    // a boat on the "floor"

    /**
     * Скользкость «пола» под лодкой по направлению g (0 - под ней пусто). Как в ванилле - среднее по блокам под днищем.
     * Slipperiness of the "floor" under the boat in the direction g (0 - nothing under it). As in vanilla - the average over
     * the blocks under the bottom.
     */
    public static float friction(Boat boat, Direction g) {
        AABB b = boat.getBoundingBox();
        Vec3 d = GravityField.vec(g).scale(0.001);
        AABB slab = b.move(d);
        Level level = boat.level();
        float sum = 0.0F;
        int n = 0;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(slab.minX, slab.minY, slab.minZ),
                BlockPos.containing(slab.maxX, slab.maxY, slab.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            for (AABB part : state.getCollisionShape(level, pos).toAabbs()) {
                AABB world = part.move(pos);
                if (world.intersects(slab) && !world.intersects(b.deflate(1.0E-5))) {
                    sum += state.getFriction(level, pos, boat);
                    n++;
                    break;
                }
            }
        }
        return n == 0 ? 0.0F : sum / n;
    }

    // ------------------------------------------------------------------------------------------
    // пассажир
    // passenger

    /**
     * «Верх» места, на котором сидит игрок; null - не сидит.
     * The "up" of the seat the player sits on; null - not sitting.
     */
    public static Direction seatUp(Player p) {
        if (!p.isPassenger()) {
            return null;
        }
        Direction up = up(p.getVehicle());
        return up == null ? Direction.UP : up;
    }

    /**
     * Повернуть рамку игрока к рамке лодки. Игра при посадке в лодку ставит взгляд по её носу, поэтому поворачиваем рамку
     * целиком. В вагонетке взгляд остаётся прежним: выравниваем только «верх», остаток поворота уходит в yaw.
     * Turn the player's frame to the boat's frame. When boarding a boat the game sets the look along its bow, so the whole
     * frame is turned. In a minecart the look stays as it was: only "up" is aligned, the rest of the turn goes into yaw.
     */
    public static void turnRider(Player p, ClimbState s, Direction up) {
        Quaternionf goal = frame(up);
        if (p.getVehicle() instanceof Boat) {
            s.frame.slerp(goal, 0.35F).normalize();
            if (Math.abs(s.frame.dot(goal)) > 0.99999F) {
                s.frame.set(goal);
            }
            return;
        }
        ClimbLogic.absorbTwistTo(p, s, goal);
    }

    /**
     * Куда игрок вылезает: рядом на тот же «пол» (сначала - куда смотрит), если занято - на саму лодку. null - не нашлось.
     * Where the player gets out: nearby on the same "floor" (first - where he looks), if occupied - onto the boat itself.
     * null - nothing found.
     */
    public static Optional<Vec3> dismount(Entity vehicle, Player p) {
        Direction up = up(vehicle);
        if (up == null) {
            return Optional.empty();
        }
        double side = (vehicle.getBbWidth() + p.getBbWidth()) * 0.5 + 0.05;
        for (int turn : new int[] {0, 90, -90, 180}) {
            float yaw = (p.getYRot() + turn) * Mth.DEG_TO_RAD;
            double x = -Mth.sin(yaw), z = Mth.cos(yaw);
            double k = side / Math.max(Math.abs(x), Math.abs(z));
            Vec3 at = vehicle.position().add(turn(up, new Vec3(x * k, 0.001, z * k)));
            if (free(p, up, at)) {
                return Optional.of(at);
            }
        }
        Vec3 top = vehicle.position().add(GravityField.vec(up).scale(vehicle.getBbHeight() + 0.001));
        return free(p, up, top) ? Optional.of(top) : Optional.empty();
    }

    private static boolean free(Player p, Direction up, Vec3 feet) {
        return p.level().noCollision(p, ClimbLogic.orientedBox(feet, up, p.getBbWidth(), p.getBbHeight()).deflate(1.0E-6));
    }
}
