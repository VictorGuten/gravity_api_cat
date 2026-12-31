package com.catstope.gravityclimb.climb;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Всё состояние лазания одного игрока. Есть на обеих сторонах:
 * клиент-владелец его считает, сервер и другие клиенты получают по сети.
 *
 * Главная идея: «рамка» (frame) - поворот из локальных координат игрока в мировые.
 * Углы взгляда игрока yRot/xRot считаются ЛОКАЛЬНЫМИ внутри рамки. Когда нормаль поверхности
 * меняется, рамка поворачивается кратчайшим поворотом (параллельный перенос), поэтому камера
 * плавно наклоняется вместе с поверхностью и никогда не «переворачивается» скачком.
 *
 * The whole climbing state of one player. Exists on both sides: the owning client computes it, the server and the other
 * clients receive it over the network.
 *
 * Main idea: the "frame" is a rotation from the player's local coordinates to the world. The look angles yRot/xRot are
 * LOCAL, inside the frame. When the surface normal changes, the frame turns by the shortest rotation (parallel transport),
 * so the camera leans smoothly together with the surface and never flips over in one jump.
 */
public final class ClimbState {
    public static final Vec3 WORLD_UP = new Vec3(0.0, 1.0, 0.0);

    /**
     * Режим лазания включён (командой или через API).
     * Climb mode switched on (command / API).
     */
    public boolean enabled;

    /**
     * Направление гравитации игрока - куда его тянет (DOWN - как в ванилле). Задаётся командой /gravity или через
     * GravityClimbAPI, сохраняется в файле игрока и после смерти. Пока гравитация не вниз, работает тот же механизм,
     * что и для лазания (рамка, повёрнутый хитбокс, камера), но без /climb игрок ходит только по «полу» своей
     * гравитации и падает в её сторону.
     * Direction of the player's gravity - where he is pulled (DOWN - vanilla). Set by /gravity or GravityClimbAPI, saved
     * with the player and kept after death. While gravity is not down, the same mechanism works as for climbing (frame,
     * turned hitbox, camera), but without /climb the player walks only on the "floor" of his gravity and falls towards it.
     */
    public net.minecraft.core.Direction gravity = net.minecraft.core.Direction.DOWN;

    /**
     * Сила гравитации (1 = как в ванилле), копия для файла состояния. Настоящее значение - модификатор атрибута
     * minecraft:gravity (GravityLogic.getStrength), его игра сохраняет и передаёт клиенту сама.
     * Gravity strength (1 = vanilla), a copy for the saved state. The real value is a modifier of the minecraft:gravity
     * attribute (GravityLogic.getStrength); the game saves it and sends it to the client by itself.
     */
    public double gravityStrength = 1.0;

    /**
     * 23.12: зона гравитации, в которой игрок сейчас (имя), null - вне зон. Сервер и свой игрок на клиенте. gravity тогда - направление зоны.
     * Name of the gravity zone the player is in now, null - outside zones. Server and the local player on the client. Inside
     * a zone "gravity" is the direction of the zone.
     */
    public String zone;
    /**
     * Своя гравитация, пока действует зона (своя сила - gravityStrength).
     * The player's own gravity, kept while a zone is active (own strength - gravityStrength).
     */
    public net.minecraft.core.Direction ownGravity = net.minecraft.core.Direction.DOWN;
    /**
     * Какая сила зоны сейчас поставлена (NaN - ещё никакая).
     * Zone strength that is applied now (NaN - none yet).
     */
    public double zoneStrength = Double.NaN;
    /**
     * 25.12: зона, из которой игрок только что вышел, и сколько тиков ещё не впускать обратно с самого края.
     * The zone the player has just left, and for how many ticks he is not let back in at its very edge.
     */
    public String leftZone;
    public int leftZoneTicks;
    /**
     * 25.12, сервер: сколько тиков ещё не душит в стене (прыжок или переворот) и не бьёт об неё (только прыжок).
     * Server: ticks left without suffocation in a wall (jump or flip) and without damage from hitting it (jump only).
     */
    public int wallGrace, jumpGrace;
    /**
     * Сервер: показывать ли игроку границы зон.
     * Server: whether to show the zone borders to the player.
     */
    public boolean showZones;
    /**
     * Клиент: сколько тиков после прыжка со стены ещё искать, куда встать, если развернуться мешают блоки.
     * Client: ticks left after a wall jump to look for a place to stand if blocks do not let the player turn around.
     */
    public int landTicks;

    /**
     * Сколько тиков подряд игрок держится за постройку без найденной поверхности (см. Settings.movingEdgeGrace()).
     * How many ticks in a row the player holds on to a structure without a surface found (see Settings.movingEdgeGrace()).
     */
    public int movingGraceTicks;

    /**
     * Палуба корабля, на которой игрок стоит, а везёт его сам мод корабля (Sable): мы игрока тогда не держим
     * (attached = false), но помним корабль - сходя с палубы на борт, игрок ищет его рёбра как прилипший.
     * The ship deck the player stands on while the ship mod itself (Sable) carries him: we do not hold the player then
     * (attached = false) but remember the ship - stepping off the deck onto its side, he looks for its edges as if attached.
     */
    public MovingSurface nativeDeck;
    /**
     * Игрок сейчас прилип к поверхности.
     * Currently stuck to a surface.
     */
    public boolean attached;

    /**
     * В какую сторону от ног вытянут хитбокс (UP - как в ванилле). Поворачивается шагами по 90 градусов.
     * Direction the hitbox extends from the feet (UP = vanilla). Turns in 90 degree steps.
     */
    public net.minecraft.core.Direction boxAxis = net.minecraft.core.Direction.UP;

    /**
     * Рамка сейчас и в прошлом тике (из координат игрока в мировые). Отрисовка плавно идёт от одной к другой.
     * Current and previous-tick frame (local -> world). Rendering interpolates between them.
     */
    public final Quaternionf frame = new Quaternionf();
    public final Quaternionf prevFrame = new Quaternionf();

    /**
     * Точная нормаль поверхности, к которой прилип игрок: куда она «смотрит» (не прилип - верх мира).
     * Exact normal of the surface the player is attached to (world up when not attached).
     */
    public Vec3 surfaceNormal = WORLD_UP;

    /**
     * Расстояние от центра кубика у ног до глаз вдоль «верха» рамки.
     * Distance from the hitbox centre to the eye along the frame's up axis.
     */
    public float eyeOffset = 1.32F;
    public float prevEyeOffset = 1.32F;

    /**
     * Сколько тиков после прыжка игрок ещё не хватается за поверхность (Settings.jumpCooldown()).
     * Ticks left after a jump during which the player does not grab surfaces (Settings.jumpCooldown()).
     */
    public int jumpCooldown;

    /**
     * 26.12: прыжок с палубы корабля (DeckJump): над каким кораблём летим (null - не летим), ось повёрнутой коробки, где
     * игрок и откуда прыгнул (в координатах корабля), сколько тиков летим и наибольшая высота (для лога).
     * A jump off a ship's deck (DeckJump): the ship we fly over (null - not flying), the axis of the turned box, where the
     * player is and where he jumped from (in the ship's coordinates), the flight ticks and the greatest height (for the log).
     */
    MovingSurface deckJump;
    net.minecraft.core.Direction deckJumpAxis;
    Vec3 deckJumpAt;
    Vec3 deckJumpFrom;
    int deckJumpTicks;
    double deckJumpTop;

    /**
     * 26.12: прыжок с быстро вращающейся палубы (DeckJump): deckJumpFree - летим сами по себе, корабль не везёт; deckThrow -
     * с какой скоростью отбросило; deckJumpUp - «верх» палубы в момент прыжка.
     * A jump off a fast spinning deck (DeckJump): deckJumpFree - we fly on our own, the ship does not carry; deckThrow - the speed
     * of the throw; deckJumpUp - the deck's "up" at the moment of the jump.
     */
    boolean deckJumpFree;
    Vec3 deckThrow = Vec3.ZERO;
    Vec3 deckJumpUp = WORLD_UP;

    /**
     * 26.12: движение корабля под ногами за последний тик (DeckJump.measure): сдвиг точки, где стоит игрок, и поворот в градусах;
     * остальное - что запомнили в прошлом тике, чтобы это посчитать.
     * The ship's movement underfoot in the last tick (DeckJump.measure): the shift of the point where the player stands and the
     * turn in degrees; the rest is what was remembered in the last tick to compute it.
     */
    Vec3 deckMove = Vec3.ZERO;
    double deckSpin;
    MovingSurface deckSeen;
    /**
     * 26.12, сервер: постройка под игроком и его точка на ней в прошлый раз (DeckJump.serverFall - урон от падения).
     * Server: the structure under the player and his point on it the last time (DeckJump.serverFall - fall damage).
     */
    MovingSurface fallDeck;
    Vec3 fallDeckLocal;
    int deckSeenTick = -1;
    Vec3 deckSeenLocal;
    Vec3 deckSeenWorld;
    Quaternionf deckSeenOrient;

    /**
     * 26.12: сколько ещё тиков после прыжка с борта корабля игрок может выходить из его блоков (WallJump.moveClear).
     * For how many more ticks after a jump off a ship's side the player may get out of its blocks (WallJump.moveClear).
     */
    int clearTicks;

    /**
     * 26.12: собственный шаг игрока по кораблю Sable за тик ownStepTick, в мире (для анимации ног и покачивания камеры).
     * The player's own step on a Sable ship in the tick ownStepTick, in the world (for the leg animation and view bobbing).
     */
    Vec3 ownStep;
    int ownStepTick = -1;

    /**
     * 23.12: «верх» тела, пока игрок летит после прыжка со стены или потолка (WallJump); null - обычный полёт.
     * The body's "up" while the player flies after a jump off a wall or ceiling (WallJump); null - normal flight.
     */
    public Vec3 keepUp;
    /**
     * Нормаль поверхности, с которой он прыгнул.
     * Normal of the surface the player jumped from.
     */
    public Vec3 jumpedFrom = WORLD_UP;
    /**
     * Плавная картинка после переворота в полёте (WallJump.turnOffset): куда, радиус, остаток сдвига, угол, тики.
     * Smooth picture after a flip in flight (WallJump.turnOffset): direction, radius, remaining offset, angle, ticks.
     */
    public Vec3 turnAxis;
    public Vec3 turnRest = Vec3.ZERO;
    public double turnRadius;
    public double turnAngle;
    public int turnTicks;

    /**
     * Прыжок от движущейся структуры (корабль, штука Create): сколько тиков ещё следить за игроком (защита от
     * «выстрела»), нормаль поверхности и сила прыжка.
     * Jump off a moving structure (a ship, a Create contraption): ticks left to watch the player (launch protection). The
     * surface normal and the jump power are in detachNormal and detachPower.
     */
    public int detachTicks;
    /**
     * 20.12: сдвиг от «движущегося блока» (лента) в этом тике и блок, от которого он взят (ClimbLogic.rideSurface).
     * Shift from a "moving block" (a belt) this tick and the block it was taken from (ClimbLogic.rideSurface).
     */
    public Vec3 rideMove = Vec3.ZERO;
    public net.minecraft.core.BlockPos ridePos;
    /**
     * 20.12 (7): в этом тике нормаль взята настоящая (наклонная лента), а не по коллизии - это не ребро.
     * This tick the true normal is used (a sloped belt), not the one from collision - it is not an edge.
     */
    public boolean onTrueSurface;
    /**
     * Нормаль поверхности и сила прыжка для detachTicks (защита от «выстрела»).
     * Surface normal and jump power for detachTicks (launch protection).
     */
    public Vec3 detachNormal = WORLD_UP;
    public double detachPower;
    /**
     * Сколько тиков после прилёта на жемчуге Края игрок хватается за поверхность рядом даже с большего расстояния.
     * Ticks after an ender pearl landing during which a nearby surface is grabbed even with a larger gap.
     */
    public int grabAssistTicks;
    /**
     * Сервер: сколько тиков после жемчуга не привязывать игрока к постройке (ClimbLogic.letGoForPearl).
     * Server: for how many ticks after a pearl not to bind the player to a structure (ClimbLogic.letGoForPearl).
     */
    public int pearlTicks;
    /**
     * Сколько тиков после захвата стены из воды или лавы прыжок не отталкивает (когда плывёшь, пробел зажат).
     * Ticks after grabbing a wall from water/lava during which jump does not push off (space is held while swimming).
     */
    public int noPushOffTicks;

    /**
     * Движущаяся поверхность (штука Create, корабль), к которой игрок прилип сейчас; null - обычный мир.
     * Пока игрок на её стене или потолке, он каждый тик сдвигается и поворачивается вместе с ней.
     * The moving surface (Create contraption, ship) the player is attached to now; null - the normal world. While he is on
     * its wall or ceiling, he is moved and turned together with it every tick.
     */
    public MovingSurface carrier;
    /**
     * Повёрнутый хитбокс (0.6.0): ось хитбокса в ЛОКАЛЬНЫХ координатах постройки alignedFor (ближайшая её ось
     * к «верху» поверхности). Пока игрок прилип к такой постройке, с её блоками он сталкивается не осевым мировым
     * хитбоксом, а коробкой, ровной относительно постройки (ClimbLogic.alignedBox). null - нет такой постройки.
     * Turned hitbox: its axis in the LOCAL coordinates of the structure alignedFor (the structure's axis closest to the
     * surface's "up"). While attached to such a structure, the player collides with its blocks not with the axis-aligned
     * world hitbox but with a box that is straight relative to the structure (ClimbLogic.alignedBox). null - no such
     * structure.
     */
    public net.minecraft.core.Direction alignedAxis;
    /**
     * Постройка, к которой относится alignedAxis.
     * The structure alignedAxis belongs to.
     */
    public MovingSurface alignedFor;
    /**
     * Зазор до поверхности постройки, найденной в этом тике, и её нормаль (зазор меньше нуля - игрок внутри её блоков).
     * Gap and normal of the carrier's surface found this tick (negative gap: the player is inside its blocks).
     */
    public double carrierGap;
    public Vec3 carrierNormal;
    /**
     * 19.12: сторона штуки, на которой стоит игрок, - нормаль её грани в КООРДИНАТАХ штуки (не поворачивается вместе
     * со штукой). Пока ноги в блоках, поверхность, смотрящая в обратную сторону (другая сторона тонкого паруса), не
     * принимается, а выталкивание идёт по этой стороне. Обновляется, только когда игрок касается грани без погружения.
     * The side of the contraption the player stands on - the normal of its face in the CONTRAPTION'S coordinates (does not
     * turn with it). While the feet are inside blocks, a surface facing the opposite way (the other side of a thin sail) is
     * not accepted, and the player is pushed out towards this side. Updated only when the player touches a face without
     * sinking into it.
     */
    public Vec3 carrierNormalLocal;
    /**
     * Штука, к которой относится carrierNormalLocal.
     * The contraption carrierNormalLocal belongs to.
     */
    public MovingSurface carrierNormalFor;
    /**
     * 19.12: штука (её объект, MovingSurface.owner), с которой игрок только что ушёл, и сколько тиков на неё не возвращаться.
     * The contraption (its object, MovingSurface.owner) the player has just left, and for how many ticks not to return to
     * it.
     */
    public Object switchFrom;
    public int switchTicks;
    /**
     * 19.12: тик игрока, в котором его выталкивали из блоков мира (удержание на месте тогда не применяется).
     * The player's tick in which he was pushed out of world blocks (holding in place is not applied then).
     */
    public int worldPushTick = Integer.MIN_VALUE;
    /**
     * 21.12: сдвиг (в мире), на который игрока в тике carrierRideTick провезла сама поверхность (ход наклонной ленты).
     * Это не ходьба (ноги, покачивание камеры и поворот тела его не считают) и не сползание (не откатываем).
     * Shift (in the world) by which the surface itself carried the player in tick carrierRideTick (the run of a sloped
     * belt). It is not walking (legs, view bobbing and body turning ignore it) and not sliding (it is not rolled back).
     */
    public Vec3 carrierRide = Vec3.ZERO;
    public int carrierRideTick = Integer.MIN_VALUE;
    /**
     * 21.12 (3): куда поверхность ВЕЗЛА игрока в этом тике, даже если он упёрся и не сдвинулся (для перехода в углу).
     * Where the surface WANTED to carry the player this tick, even if he was blocked and did not move (for passing a
     * corner).
     */
    public Vec3 carrierRideWant = Vec3.ZERO;
    /**
     * 21.12 (3): сколько тиков ход ленты не может вернуть игрока на прежнюю ленту (switchFrom); клавишами - можно.
     * For how many ticks the belt's run cannot return the player to the previous belt (switchFrom); the movement keys can.
     */
    public int rideBackTicks;
    /**
     * Где был центр кубика у ног в конце прошлого тика: в координатах постройки и в мире.
     * Where the player's foot cube centre was at the end of the last tick: in the carrier's local coordinates and in the world.
     */
    public Vec3 carrierLocal;
    public Vec3 carrierWorld;
    /**
     * Поворот постройки (из её координат в мировые) в конце прошлого тика.
     * The carrier's orientation (local -> world) at the end of the last tick.
     */
    public Quaternionf carrierOrient;
    /**
     * Постройка, к которой относятся три значения выше.
     * The carrier the three values above belong to.
     */
    public MovingSurface carrierSaved;
    /**
     * carrierLocal и carrierWorld записаны в начале этого тика игрока (до его собственного шага).
     * carrierLocal/carrierWorld were set at the start of this player tick (before the player's own step).
     */
    public boolean carrierPreValid;
    /**
     * Сколько тиков подряд игрок не нажимает клавиши движения (удержание на месте на структуре, 18.12).
     * How many ticks in a row the player presses no movement keys (holding in place on a structure).
     */
    public int idleTicks;
    /**
     * Перенос в этом тике поставил игрока ровно в точку carrierLocal - её не пересчитывать из мира (18.12).
     * The carry of this tick put the player exactly at carrierLocal - do not recompute it from the world.
     */
    public boolean carryPinned;
    /**
     * Структура, к которой прилип игрок, поворачивалась в этом тике (18.12: на вращающихся - поведение 0.6.0).
     * The structure the player is attached to was turning this tick.
     */
    public boolean carrierRotating;
    /**
     * Рамка игрока в координатах структуры (конец прошлого тика); по ней рамка жёстко поворачивается вместе со структурой (18.12).
     * The player's frame in the structure's coordinates (end of the last tick); the frame turns rigidly with the structure
     * by it.
     */
    public org.joml.Quaternionf carrierFrameLocal;
    /**
     * Неподвижная точка постройки (в её координатах и в мире) при последнем переносе: по ней видно, как двигалась сама
     * постройка.
     * A fixed point of the carrier (in its local coords and in the world) at the last carry call: shows how the carrier itself moved.
     */
    public Vec3 shipPointLocal;
    public Vec3 shipPointWorld;
    /**
     * Тик игрока, в котором уже добавлен вертикальный сдвиг корабля (чтобы не добавить его дважды).
     * The player's tick in which the ship's vertical shift was already added (so as not to add it twice).
     */
    public int shipMoveTick = Integer.MIN_VALUE;

    /**
     * 22.12: Shift на краю блока. Игрок стоит на прежней грани (surfaceNormal не меняется), а рамка - камера и модель -
     * чуть наклонена за край: сюда. Null - обычный наклон по поверхности. Считается каждый тик в ClimbLogic.probe.
     * Sneaking at a block edge. The player stands on the previous face (surfaceNormal does not change), and the frame -
     * camera and model - leans slightly over the edge: towards this. Null - normal lean along the surface. Computed every
     * tick in ClimbLogic.probe.
     */
    public Vec3 peekTarget;

    /**
     * 22.12: на сколько блоков модель и камера опущены в блок под ногами (песок душ, грязь), сейчас и в прошлом тике.
     * Только картинка: хитбокс и физика стоят на грани. См. UnderFeet.updateSink.
     * How many blocks the model and the camera are lowered into the block underfoot (soul sand, mud), now and in the last
     * tick. Only the picture: the hitbox and the physics stay on the face. See UnderFeet.updateSink.
     */
    public float sink;
    public float prevSink;

    /**
     * 22.12: спокойная камера на мелком рельефе (лестница для маленькой модели). Только свой игрок на клиенте.
     * Calm camera on small relief (stairs for a small model). Only the local player on the client.
     */
    public final CalmView calmView = new CalmView();
    /**
     * 22.12: «верх» игрока для правил поиска поверхности, пока камера сглажена: идёт за поверхностью с обычной скоростью.
     * Null - сглаживания нет, берём «верх» рамки.
     * The player's "up" for the surface search rules while the camera is smoothed: follows the surface at the normal speed.
     * Null - no smoothing, the frame's "up" is used.
     */
    public Vec3 ruleUp;
    /**
     * 31.12: плавная камера (рамка догоняет поверхность). / The smooth camera (the frame catches up with the surface).
     */
    final CameraSpring spring = new CameraSpring();
    /**
     * 31.12: на какой поворот (в мире) модель впереди рамки камеры, сейчас и тик назад. По рамке модели (moveFrame) игрок ходит и
     * рисуется; камера и прицел - по frame.
     * By what turn (in the world) the model is ahead of the camera frame, now and a tick ago. The player walks and is drawn by the
     * model's frame (moveFrame); the camera and the aim go by frame.
     */
    final Quaternionf bodyTilt = new Quaternionf();
    final Quaternionf prevBodyTilt = new Quaternionf();
    /**
     * 31.12: рамка модели в координатах рамки камеры, как она идёт по сети: сервер хранит, чужой клиент рисует по ней.
     * The model's frame in the coordinates of the camera frame, as it goes over the network: the server stores it, another client
     * draws by it.
     */
    public final Quaternionf netBody = new Quaternionf();
    final Quaternionf lastSentBody = new Quaternionf();

    /**
     * 31.12: рамка, по которой игрок ходит: рамка модели. Камера может отставать, и по ней клавиши уводили бы вбок.
     * The frame the player walks by: the model's frame. The camera may lag, and by it the keys would lead sideways.
     */
    public Quaternionf moveFrame() {
        return bodyTilt.mul(frame, new Quaternionf()).normalize();
    }

    /** Рамка модели в координатах рамки камеры. / The model's frame in the coordinates of the camera frame. */
    Quaternionf bodyInFrame() {
        return frame.conjugate(new Quaternionf()).mul(moveFrame()).normalize();
    }

    /** Чужой игрок: наклон модели по присланному. / Another player: the model's tilt from what was received. */
    void tiltFromNet() {
        bodyTilt.set(frame).mul(netBody).mul(frame.conjugate(new Quaternionf())).normalize();
    }

    /**
     * 31.12: и камера, и модель уже стоят ровно по миру - можно отдать ходьбу ванили. Одного «верха» мало: ваниль идёт по yaw, и пока
     * поворот вокруг вертикали не ушёл в yaw (absorbTwist), она вела бы не туда.
     * Both the camera and the model already stand straight in the world - walking can be left to vanilla. "Up" alone is not enough:
     * vanilla walks by yaw, and until the turn around the vertical has gone into yaw (absorbTwist), it would lead the wrong way.
     */
    public boolean standsStraight() {
        return Math.abs(frame.w) > 0.9997F && Math.abs(bodyTilt.w) > 0.9997F;
    }

    /**
     * 22.12: в прошлом тике игрок сходил со ступеньки (ClimbLogic.onStairs): на бегу опора бывает дальше одного шага.
     * In the last tick the player was stepping down a stair (ClimbLogic.onStairs): when running, the support may be farther
     * than one step.
     */
    public boolean steppingDown;

    /**
     * Стена, выбранная во внутреннем углу; помним её, пока рамка до неё не довернётся.
     * Wall chosen at an inner corner; kept until the frame has turned onto it.
     */
    public Vec3 lockedTarget;
    public int lockTicks;

    // --- чужие игроки: последнее состояние, полученное от сервера
    // --- remote players: last state received from the server
    public final Quaternionf netFrame = new Quaternionf();
    public float netEyeOffset = 1.32F;

    /**
     * 27.12: поза, которую игрок сам выбрал на своём клиенте (стоя, присев, ползком), - для сервера; null - ещё не пришла.
     * The pose the player chose on his own client (standing, crouching, crawling) - for the server; null - not received yet.
     */
    public net.minecraft.world.entity.Pose netPose;
    /**
     * 27.12: скорость ног в пятидесятых долях (LEGS_SCALE) - с клиента самого игрока, для показа другим.
     * Leg speed in fiftieths (LEGS_SCALE) - from the player's own client, to show to the others.
     */
    public byte netLegs;
    public static final float LEGS_SCALE = 50.0F;

    // --- свой игрок: что в последний раз отправлено на сервер
    // --- local player: what was sent to the server last
    final Quaternionf lastSentFrame = new Quaternionf();
    float lastSentEye = -1.0F;
    byte lastSentPose = -1;
    byte lastSentLegs;
    MovingSurface.NetKey lastSentCarrier;
    byte lastSentCarrierAxis;
    Vec3 lastSentLocal = Vec3.ZERO;

    /**
     * Структура, к которой прилип этот игрок, как её прислала сеть: сетевой номер (-1 - нет),
     * точка центра кубика у ног и рамка в координатах структуры. По ним другие клиенты ставят игрока
     * на свою копию структуры (иначе из-за сетевой задержки он отставал от быстро вращающейся штуки).
     * The structure this player is attached to, as received over the network: its network id (-1 - none), the point of the
     * foot cube centre and the frame in the structure's coordinates. Other clients use them to put the player on their own
     * copy of the structure (otherwise network delay made him lag behind a fast spinning contraption).
     */
    public MovingSurface.NetKey netCarrierKey;
    public Vec3 netCarrierLocal = Vec3.ZERO;
    public final Quaternionf netCarrierFrame = new Quaternionf();
    /**
     * 21.12: ось повёрнутого хитбокса в координатах штуки - по сети (сервер и чужие клиенты строят по ней ту же коробку).
     * Axis of the turned hitbox in the contraption's coordinates, from the network (the server and other clients build the
     * same box from it).
     */
    public net.minecraft.core.Direction netCarrierAxis = net.minecraft.core.Direction.UP;
    /**
     * 21.12: сколько тиков после удара не удерживать игрока на месте - чтобы отталкивание сдвинуло его вдоль поверхности.
     * For how many ticks after a hit the player is not held in place, so that the knockback moves him along the surface.
     */
    public int knockTicks;
    boolean lastSentAttached;
    net.minecraft.core.Direction lastSentAxis = net.minecraft.core.Direction.UP;
    int ticksSinceSend;

    // --- отрисовка
    // --- rendering
    public boolean renderPushed;
    /**
     * Рамка, с которой модель рисуется в этом кадре (ник над головой отменяет её, чтобы смотреть в камеру).
     * Frame used for the model this frame (name tags undo it to face the camera).
     */
    public final Quaternionf renderFrameCache = new Quaternionf();

    // --- отладка (только свой игрок на клиенте; видно по F3 и F3+B)
    // --- debug (owning client only; shown with F3 and F3+B)
    /**
     * kind: 0 - слишком далеко или пропущена, 1 - касаемся, 2 - выбранная поверхность, 3 - стена, на которую залезаем
     * kind: 0 = too far / ignored, 1 = touching, 2 = chosen surface, 3 = wall being climbed onto
     */
    public record DebugEntry(Vec3 point, Vec3 normal, double gap, int kind) {}
    public final java.util.List<DebugEntry> debugEntries = new java.util.ArrayList<>();
    /**
     * Отладка: куда игрок хочет идти, наименьший найденный зазор до поверхности и строка состояния для F3.
     * Debug: where the player wants to go, the smallest gap to a surface found, and the status line for F3.
     */
    public Vec3 debugIntent;
    public double debugMinGap;
    public String debugInfo = "";
    /**
     * F3: кто в этом тике переместил игрока вместе с движущейся постройкой ("" - никто).
     * F3: who moved the player with the moving structure this tick ("" - nobody).
     */
    public String debugCarry = "";
    /**
     * F3, шаг за этот тик: сколько просили у move(), сколько move() сдвинул на самом деле и где игрок был до move().
     * F3 step breakdown for this tick: what we asked move() for, what move() really did, and the player's position before move().
     */
    public Vec3 debugAsked = Vec3.ZERO;
    public Vec3 debugMoved = Vec3.ZERO;
    public Vec3 debugMoveStart;
    /**
     * F3: разбор прошлого тика, его и видно на экране.
     * F3: last tick's breakdown, shown on screen.
     */
    public String debugStep = "";

    /**
     * Гравитация игрока не вниз (своя).
     * The player's gravity is not down (custom).
     */
    public boolean hasCustomGravity() {
        return gravity != net.minecraft.core.Direction.DOWN;
    }

    /**
     * Работает ли наш механизм (рамка, поверхности, своя физика): включено лазание или гравитация не вниз.
     * Whether our mechanism works (frame, surfaces, own physics): climbing is on or gravity is not down.
     */
    public boolean active() {
        return enabled || hasCustomGravity();
    }

    /**
     * «Верх» по гравитации в мире - противоположно тому, куда тянет (для гравитации вниз - (0, 1, 0)).
     * "Up" by gravity in the world - opposite to where it pulls (for gravity down - (0, 1, 0)).
     */
    public Vec3 gravityUp() {
        net.minecraft.core.Direction u = gravity.getOpposite();
        return new Vec3(u.getStepX(), u.getStepY(), u.getStepZ());
    }

    /**
     * Куда сейчас смотрит «верх» игрока в мире (рамка * (0,1,0)).
     * Where the player's "up" points in the world now (frame * (0,1,0)).
     */
    public Vec3 up() {
        Vector3f u = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        return new Vec3(u.x, u.y, u.z);
    }

    /**
     * Только Y-компонента «верха» (быстро, без создания векторов). 1 = стоит ровно на полу.
     * Only the Y component of "up" (fast, creates no vectors). 1 = standing straight on the floor.
     */
    public float upY() {
        // y-компонента рамка * (0,1,0)
        // y component of frame * (0,1,0)
        float x = frame.x, y = frame.y, z = frame.z, w = frame.w;
        return 1.0F - 2.0F * (x * x + z * z);
    }

    /**
     * Рамка и прошлая рамка без поворота - игрок стоит как в ванилле.
     * The frame and the previous frame are not turned - the player stands as in vanilla.
     */
    public boolean isFrameUpright() {
        return isIdentity(frame) && isIdentity(prevFrame);
    }

    /**
     * Нужно ли рисовать/целиться не по-ванильному: режим включён, рамка повёрнута
     * или хитбокс ещё не вернулся вертикально.
     * Whether to draw and aim in a non-vanilla way: the mode is on, the frame is turned or the hitbox is not upright again
     * yet.
     */
    public boolean isVisualActive() {
        return enabled || hasCustomGravity() || !isIdentity(frame) || !isIdentity(prevFrame)
                || boxAxis != net.minecraft.core.Direction.UP;
    }

    /**
     * Рамка для отрисовки между тиками: плавная интерполяция (slerp) от прошлой к текущей.
     * The frame for drawing between ticks: smooth interpolation (slerp) from the previous one to the current one.
     */
    public Quaternionf renderFrame(float partialTick, Quaternionf dest) {
        if (partialTick >= 1.0F) {
            return dest.set(frame);
        }
        return prevFrame.slerp(frame, partialTick, dest);
    }

    /**
     * Поворот «никакой» (единичный кватернион).
     * "No" rotation (identity quaternion).
     */
    public static boolean isIdentity(Quaternionf q) {
        return Math.abs(q.x) < 1.0E-6F && Math.abs(q.y) < 1.0E-6F && Math.abs(q.z) < 1.0E-6F;
    }

    // ------------------------------------------------------------------------------------------
    // сохранение в файл игрока (NBT)
    // saving to the player file (NBT)

    /**
     * Ключ, под которым данные лазания лежат в NBT игрока.
     * The key under which the climbing data is stored in the player's NBT.
     */
    // Старое имя мода оставлено нарочно: после переименования (0.4.0) сохранённые миры читают режим лазания как раньше.
    // The old mod name is kept on purpose: after the renaming (0.4.0) saved worlds still read the climbing mode as before.
    public static final String NBT_KEY = "gravity_api_cat_climb";

    /**
     * Записать состояние в NBT игрока (вызывается при сохранении мира и выходе из игры).
     * Пишем только если есть что сохранять: режим включён или игрок ещё не вернулся в обычную позу.
     * Write the state to the player's NBT (called when the world is saved and when leaving the game). Written only if there
     * is something to save: the mode is on or the player is not back in the normal pose yet.
     */
    public void save(net.minecraft.nbt.CompoundTag playerTag) {
        if (!isVisualActive() && zone == null) {
            return;
        }
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
        t.putBoolean("Enabled", enabled);
        t.putBoolean("Attached", attached);
        t.putByte("Axis", (byte) boxAxis.get3DDataValue());
        t.putFloat("FrameX", frame.x);
        t.putFloat("FrameY", frame.y);
        t.putFloat("FrameZ", frame.z);
        t.putFloat("FrameW", frame.w);
        t.putFloat("Eye", eyeOffset);
        t.putByte("Gravity", (byte) (zone != null ? ownGravity : gravity).get3DDataValue());
        if (zone != null) { // вышел из игры в зоне: останется в ней, своя гравитация не потеряется / left the game inside a zone: stays in it, own gravity is kept
            t.putString("Zone", zone);
            t.putByte("ZoneGravity", (byte) gravity.get3DDataValue());
        }
        t.putDouble("GravityStrength", gravityStrength);
        playerTag.put(NBT_KEY, t);
    }

    /**
     * Прочитать состояние из NBT игрока (при входе в мир, до того как игрок появится).
     * Позиция игрока уже прочитана ванилью - это точка ног; хитбокс перестроит ваниль сразу после
     * (reapplyPosition), и он уже будет повёрнут по сохранённой оси.
     * Read the state from the player's NBT (when entering the world, before the player appears). Vanilla has already read
     * the player's position - it is the feet point; vanilla rebuilds the hitbox right after that (reapplyPosition), and it
     * will already be turned along the saved axis.
     */
    public void load(net.minecraft.nbt.CompoundTag playerTag) {
        if (!playerTag.contains(NBT_KEY, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return;
        }
        net.minecraft.nbt.CompoundTag t = playerTag.getCompound(NBT_KEY);
        enabled = t.getBoolean("Enabled");
        // гравитация: в старых сохранениях её нет - вниз, сила 1
        // gravity: old saves do not have it - down, strength 1
        gravity = t.contains("Gravity") ? net.minecraft.core.Direction.from3DDataValue(t.getByte("Gravity"))
                : net.minecraft.core.Direction.DOWN;
        double strength = t.contains("GravityStrength") ? t.getDouble("GravityStrength") : 1.0;
        gravityStrength = Double.isFinite(strength) ? strength : 1.0;
        zoneStrength = Double.NaN;
        zone = t.contains("Zone") ? t.getString("Zone") : null;
        ownGravity = gravity;
        if (zone != null) {
            gravity = net.minecraft.core.Direction.from3DDataValue(t.getByte("ZoneGravity"));
        }
        boxAxis = net.minecraft.core.Direction.from3DDataValue(t.getByte("Axis"));
        Quaternionf q = new Quaternionf(t.getFloat("FrameX"), t.getFloat("FrameY"), t.getFloat("FrameZ"), t.getFloat("FrameW"));
        if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w) || q.lengthSquared() < 1.0E-6F) {
            q.identity(); // повреждённые данные - стоим ровно / damaged data - stand straight
        }
        q.normalize();
        frame.set(q);
        prevFrame.set(q);
        netFrame.set(q);
        attached = active() && t.getBoolean("Attached");
        surfaceNormal = attached ? up() : gravityUp();
        float eye = t.getFloat("Eye");
        eyeOffset = Float.isFinite(eye) && eye > 0.0F ? Math.min(eye, 4.0F) : 1.32F;
        prevEyeOffset = eyeOffset;
        netEyeOffset = eyeOffset;
        lockedTarget = null;
        lockTicks = 0;
        jumpCooldown = 0;
    }

    /**
     * Сбросить ориентацию в ванильную: рамка ровно, не прилип. Ось хитбокса меняет вызывающий код
     * (вместе с перестройкой хитбокса).
     * Reset the orientation to vanilla: the frame is straight, not attached. The hitbox axis is changed by the calling code
     * (together with rebuilding the hitbox).
     */
    public void resetOrientation() {
        frame.identity();
        prevFrame.identity();
        netFrame.identity();
        surfaceNormal = WORLD_UP; // своя гравитация: рамка потом сама повернётся к её «верху» / custom gravity: the frame then turns to its "up" by itself
        attached = false;
        lockedTarget = null;
        lockTicks = 0;
        carrier = null;
        carrierSaved = null;
        keepUp = null;
        turnTicks = 0;
        alignedAxis = null;
        alignedFor = null;
        carrierNormalLocal = null;
        carrierNormalFor = null;
        jumpCooldown = 0;
        deckJump = null;
        clearTicks = 0;
        grabAssistTicks = 0;
        noPushOffTicks = 0;
    }
}
