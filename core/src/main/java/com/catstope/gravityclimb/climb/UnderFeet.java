package com.catstope.gravityclimb.climb;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * «Блок под ногами» по СВОЕМУ низу игрока (22.12) - одно место на весь мод.
 *
 * Ваниль ищет его по низу мира и сообщает блоку «на тебя наступили» (Block.stepOn), только если игрок упёрся вниз
 * по Y мира. На стене и потолке этого не бывает, поэтому магма не жгла, слизь не тормозила и т.д. Здесь блок ищется
 * по оси хитбокса, и блоку сообщаем сами - без правки каждого блока отдельно, в том числе для блоков других модов.
 *
 * Только для обычных блоков мира и только когда хитбокс повёрнут. На полу (хитбокс стоит ровно) и на движущихся
 * постройках (Create, Sable) ничего не меняется.
 *
 * The "block underfoot" along the player's OWN down - one place for the whole mod.
 *
 * Vanilla looks for it along the world's down and tells the block "you were stepped on" (Block.stepOn) only if the player
 * ran into something down the world's Y. This never happens on walls and ceilings, so magma did not burn, slime did not slow
 * down and so on. Here the block is found along the hitbox axis and we tell it ourselves - without correcting each block
 * separately, including blocks of other mods.
 *
 * Only for ordinary world blocks and only when the hitbox is turned. On the floor (the hitbox stands straight) and on moving
 * structures (Create, Sable) nothing changes.
 */
public final class UnderFeet {
    private UnderFeet() {}

    /**
     * На сколько вглубь поверхности смотреть (доля для игрока обычной ширины).
     * How deep into the surface to look (a share for a player of normal width).
     */
    private static final double DEPTH = 0.05;
    /**
     * Медленнее этой скорости (блоков за тик) от слизи и кровати не отскакиваем - встаём на них.
     * Slower than this speed (blocks per tick) slime and beds do not bounce the player - he lands on them.
     */
    private static final double MIN_BOUNCE = 0.2;
    /**
     * Сколько тиков после отскока не прилипать обратно.
     * How many ticks after a bounce not to stick back.
     */
    private static final int BOUNCE_COOLDOWN = 3;

    /**
     * Наш ли это случай: игрок держится за обычные блоки повёрнутым хитбоксом (стена, потолок, своя гравитация).
     * Whether this is our case: the player holds on to ordinary blocks with a turned hitbox (wall, ceiling, own gravity).
     */
    public static boolean handles(Player p) {
        ClimbState s = ClimbLogic.state(p);
        return s.boxAxis != Direction.UP && s.attached && s.carrier == null && s.netCarrierKey == null
                && ClimbLogic.physicsActive(p, s);
    }

    /**
     * Блок, на котором стоят ноги, если «верх» игрока - axis. Как в ванилле, блок ищется под всей подошвой, и берётся
     * ближайший к её середине: стоя на самом краю льда, игрок стоит на льду, а не на воздухе. Null - под ногами пусто.
     * The block the feet stand on if the player's "up" is axis. As in vanilla, the block is searched for under the whole
     * sole, and the one closest to its middle is taken: standing at the very edge of ice, the player stands on ice and not
     * on air. Null - nothing underfoot.
     */
    public static BlockPos find(Player p, Direction axis) {
        double w = p.getBbWidth();
        double h = w * 0.5 - 1.0E-3 * w;
        double depth = DEPTH * w / com.catstope.gravityclimb.Config.CLIMB_BOX_SIZE;
        Vec3 up = ClimbLogic.axisVec(axis);
        // середина подошвы: от кубика у ног, поэтому верно и когда хитбокс ещё не довернулся к axis
        // the middle of the sole: from the foot cube, so it is right even while the hitbox has not yet turned to axis
        Vec3 sole = ClimbLogic.anchor(p).subtract(up.scale(w * 0.5));
        Vec3 deep = sole.subtract(up.scale(depth));
        double sx = axis.getAxis() == Direction.Axis.X ? 0.0 : h;
        double sy = axis.getAxis() == Direction.Axis.Y ? 0.0 : h;
        double sz = axis.getAxis() == Direction.Axis.Z ? 0.0 : h;
        return p.level().findSupportingBlock(p, new AABB(sole, deep).inflate(sx, sy, sz)).orElse(null);
    }

    /**
     * Блок под ногами игрока сейчас или null, если пусть решает ваниль.
     * The block under the player's feet now, or null if vanilla should decide.
     */
    public static BlockPos current(Player p) {
        return handles(p) ? find(p, ClimbLogic.state(p).boxAxis) : null;
    }

    /**
     * Сообщить блоку «на тебя наступили» (раз в тик: у своего игрока на клиенте - после шага, на сервере - в тике игрока).
     * Блоки меняют скорость, считая вертикалью Y мира (слизь тормозит X/Z), поэтому на время вызова скорость
     * переводится в координаты игрока, а потом обратно.
     * Tell the block "you were stepped on" (once per tick: for the local player on the client - after the step, on the
     * server - in the player's tick). Blocks change the speed taking the world's Y for the vertical (slime slows X/Z), so
     * for the time of the call the speed is converted to the player's coordinates and then back.
     */
    public static void step(Player p) {
        BlockPos pos = current(p);
        if (pos == null) {
            return;
        }
        Level level = p.level();
        BlockState state = level.getBlockState(pos);
        withLocalMotion(p, ClimbLogic.state(p).boxAxis, () -> state.getBlock().stepOn(level, pos, state, p));
    }

    /**
     * Своя гравитация: игрок упал на «пол» со скоростью fall. Слизь и кровать подбрасывают (сам блок решает, как сильно),
     * но вдоль оси гравитации. Возвращает true, если отскочил. На Shift блоки сами не подбрасывают.
     * Own gravity: the player fell on the "floor" with the speed fall. Slime and beds toss him (the block itself decides how
     * strongly), but along the gravity axis. Returns true if bounced. When sneaking, the blocks do not toss.
     */
    static boolean bounce(Player p, ClimbState s, Vec3 fall) {
        Vec3 up = s.gravityUp();
        if (fall.dot(up) > -MIN_BOUNCE) {
            return false;
        }
        Direction axis = s.gravity.getOpposite();
        BlockPos pos = find(p, axis);
        if (pos == null) {
            return false;
        }
        Level level = p.level();
        Vec3 before = p.getDeltaMovement();
        p.setDeltaMovement(fall);
        withLocalMotion(p, axis, () -> level.getBlockState(pos).getBlock().updateEntityAfterFallOn(level, p));
        double back = p.getDeltaMovement().dot(up);
        if (back <= 1.0E-3) {
            p.setDeltaMovement(before);
            return false;
        }
        // вдоль «пола» - скорость после столкновения, вверх - то, что дал блок
        // along the "floor" - the speed after the collision, up - what the block gave
        p.setDeltaMovement(before.subtract(up.scale(before.dot(up))).add(up.scale(back)));
        s.jumpCooldown = Math.max(s.jumpCooldown, BOUNCE_COOLDOWN);
        p.resetFallDistance();
        return true;
    }

    /**
     * Выполнить action, пока скорость игрока записана так, будто его «верх» (axis) - это Y мира.
     * Run action while the player's speed is written as if his "up" (axis) were the world's Y.
     */
    private static void withLocalMotion(Player p, Direction axis, Runnable action) {
        Quaternionf toLocal = new Quaternionf().rotationTo(axis.getStepX(), axis.getStepY(), axis.getStepZ(), 0.0F, 1.0F, 0.0F);
        Vec3 world = p.getDeltaMovement();
        Vec3 local = rotate(toLocal, world);
        p.setDeltaMovement(local);
        action.run();
        Vec3 after = p.getDeltaMovement();
        // блок скорость не тронул - вернуть точно ту же, без потерь на округлении
        // the block did not touch the speed - return exactly the same one, without rounding losses
        p.setDeltaMovement(after.equals(local) ? world : rotate(toLocal.conjugate(), after));
    }

    private static Vec3 rotate(Quaternionf q, Vec3 v) {
        Vector3f r = q.transform(new Vector3f((float) v.x, (float) v.y, (float) v.z));
        return new Vec3(r.x, r.y, r.z);
    }

    /**
     * Сервер: шаг прилипшего игрока вместо ванильного travel. Ваниль на сервере каждый тик «роняет» игрока по низу мира
     * (после тика он возвращается в точку, присланную клиентом). У висящего на стене эта скорость копилась без конца:
     * магма и другие блоки проверялись ниже настоящих ног, а при любом уроне накопленная скорость уходила клиенту и
     * стаскивала игрока вниз. Здесь игрок остаётся на месте; скорость от удара живёт и затухает, как у стоящего на полу.
     * Со своей гравитацией в воздухе скорость падения считается по её оси. Возвращает false - пусть работает ваниль.
     *
     * Server: the step of an attached player instead of vanilla travel. Vanilla on the server "drops" the player down the
     * world every tick (after the tick he returns to the point sent by the client). For a player hanging on a wall this
     * speed piled up without end: magma and other blocks were checked below the real feet, and on any damage the piled-up
     * speed went to the client and dragged the player down. Here the player stays in place; the speed from a hit lives and
     * fades as for one standing on the floor. With own gravity in the air the fall speed is counted along its axis. Returns
     * false - let vanilla work.
     */
    static boolean serverTravel(Player p, ClimbState s) {
        boolean stands = handles(p);
        boolean falls = !stands && !s.attached && s.hasCustomGravity() && ClimbLogic.physicsActive(p, s)
                && !p.isInWater() && !p.isInLava() && !p.onClimbable();
        if (!stands && !falls) {
            return false;
        }
        Vec3 v = p.getDeltaMovement();
        boolean ground = p.onGround();
        // с места не сдвигает, но огонь, кактус и т.п. проверяет
        // does not move him, but checks fire, cactus and the like
        p.move(net.minecraft.world.entity.MoverType.SELF, Vec3.ZERO);
        // «на земле» прислал клиент; move() без шага вниз его сбросил бы
        // "on ground" was sent by the client; move() without a downward step would reset it
        p.setOnGround(ground);
        if (stands) {
            p.setDeltaMovement(v.scale(0.6 * 0.91));
        } else {
            Vec3 up = s.gravityUp();
            double along = v.dot(up);
            p.setDeltaMovement(v.subtract(up.scale(along)).scale(0.91).add(up.scale((along - p.getGravity()) * 0.98)));
        }
        return true;
    }

    /**
     * Раз в тик: на сколько опустить модель и камеру. У песка душ и грязи на вид полный блок, а стоять можно чуть ниже
     * его верха - на полу ноги проваливаются. На стене и потолке грань у них полная, поэтому опускаем картинку на ту же
     * глубину. Глубина берётся из самого блока (вид минус коллизия), так что работает и с блоками других модов.
     * Once per tick: how far to lower the model and the camera. Soul sand and mud look like a full block, but one stands
     * slightly below its top - on the floor the feet sink in. On walls and ceilings their face is full, so the picture is
     * lowered by the same depth. The depth is taken from the block itself (its look minus its collision), so it works with
     * blocks of other mods too.
     */
    static void updateSink(Player p, ClimbState s) {
        s.prevSink = s.sink;
        BlockPos pos = current(p);
        float target = pos == null ? 0.0F : sinkDepth(p, pos);
        s.sink += (target - s.sink) * 0.5F;
        if (Math.abs(target - s.sink) < 1.0E-3F) {
            s.sink = target;
        }
    }

    private static float sinkDepth(Player p, BlockPos pos) {
        BlockState state = p.level().getBlockState(pos);
        net.minecraft.world.phys.shapes.VoxelShape solid = state.getCollisionShape(p.level(), pos);
        if (solid.isEmpty() || !net.minecraft.world.level.block.Block.isShapeFullBlock(state.getShape(p.level(), pos))) {
            return 0.0F;
        }
        // грань, на которой стоим, должна быть полной: у мёда бока и так утоплены - там опускать нечего
        // the face we stand on must be full: the sides of honey are inset already - nothing to lower there
        Direction face = ClimbLogic.state(p).boxAxis;
        double rim = face.getAxisDirection() == Direction.AxisDirection.POSITIVE
                ? 1.0 - solid.max(face.getAxis()) : solid.min(face.getAxis());
        double depth = 1.0 - solid.max(Direction.Axis.Y);
        if (rim > 1.0E-3 || depth < 1.0E-3) {
            return 0.0F;
        }
        return (float) Math.min(depth, p.getBbWidth() * 0.25); // маленькая модель не должна утонуть целиком / a small model must not sink completely
    }

    /**
     * Строка для F3: блок под ногами и его трение (у льда 0.98, у обычных блоков 0.6).
     * A line for F3: the block underfoot and its friction (ice 0.98, ordinary blocks 0.6).
     */
    public static String debug(Player p) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.attached || s.boxAxis == Direction.UP) {
            return "";
        }
        BlockPos pos = current(p);
        if (pos == null) {
            return "under feet: -";
        }
        BlockState state = p.level().getBlockState(pos);
        Vec3 v = p.getDeltaMovement();
        Vec3 n = s.surfaceNormal;
        return String.format("under feet: %s | friction %.2f | slide %.3f",
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                state.getFriction(p.level(), pos, p), v.subtract(n.scale(v.dot(n))).length());
    }
}
