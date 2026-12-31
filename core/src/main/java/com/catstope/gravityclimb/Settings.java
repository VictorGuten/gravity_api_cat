package com.catstope.gravityclimb;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;

/**
 * 25.12: настройки, которые меняются на ходу: в игре (Моды - Gravity Climb API - Настройки) или в файле
 * config/gravity_climb_api-client.toml и ...-server.toml. Клиентские - у каждого игрока свои; серверные - правила мира: их задаёт
 * сервер (в одиночной игре - сам игрок, зайдя в мир) и сам рассылает игрокам.
 * 26.12: сюда же переехали числа физики из Config (разделы camera и physics). У каждого есть пределы: число за пределом
 * NeoForge сам заменяет ближайшим пределом.
 *
 * Settings that can be changed on the fly: in the game (Mods - Gravity Climb API - Config) or in the files
 * config/gravity_climb_api-client.toml and ...-server.toml. Client settings are personal; server settings are world rules:
 * the server sets them (in singleplayer - the player himself, inside a world) and sends them to the players. The physics
 * numbers from Config live here too (sections camera and physics). Each has limits: NeoForge replaces a number outside the
 * limits with the nearest limit.
 */
public final class Settings {
    private Settings() {}

    /**
     * Куда горит огонь.
     * Which way the fire burns.
     */
    public enum FireUp implements TranslatableEnum {
        /**
         * Вместе с телом: от ног к голове, как на обычном полу.
         * Together with the body: from feet to head, as on a normal floor.
         */
        BODY,
        /**
         * Вверх по миру, вокруг хитбокса.
         * World up, around the hitbox.
         */
        WORLD;

        @Override
        public Component getTranslatedName() {
            return Component.translatable("gravity_climb_api.configuration.gravityFire." + this.name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * 31.12: защита от укачивания. Числа - плавность камеры в секундах и порог отставания в градусах: модель поворачивается сразу, камера её догоняет
     * (climb/CameraSpring). 0 - камера поворачивается вместе с моделью. На прилипание не влияет: поверхность мод ищет по отдельному
     * «верху» с обычной скоростью (ClimbState.ruleUp).
     * Motion sickness protection. The numbers are the camera smoothness in seconds and the lag limit in degrees: the model turns at once, the camera catches up
     * with it (climb/CameraSpring). 0 - the camera turns together with the model. Does not affect sticking: the mod looks for the
     * surface by a separate "up" with the ordinary speed (ClimbState.ruleUp).
     */
    public enum CameraComfort implements TranslatableEnum {
        /** Самая спокойная. / The calmest. */
        NEWCOMER(0.5F, 45.0F),
        /** Обычная. / The ordinary one. */
        USED(0.3F, 45.0F),
        /** Как было до 31.12. / As it was before. */
        ASTRONAUT(0.0F, 0.0F),
        /** Свои числа - ползунки ниже. / Own numbers - the sliders below. */
        CUSTOM(0.0F, 0.0F);

        final float smooth, lag;

        CameraComfort(float smooth, float lag) {
            this.smooth = smooth;
            this.lag = lag;
        }

        @Override
        public Component getTranslatedName() {
            return Component.translatable("gravity_climb_api.configuration.cameraComfort." + this.name().toLowerCase(Locale.ROOT));
        }
    }

    private static final ModConfigSpec.Builder CLIENT = new ModConfigSpec.Builder();

    private static final ModConfigSpec.EnumValue<FireUp> GRAVITY_FIRE = CLIENT
            .comment("Огонь при изменённой гравитации: BODY - вместе с телом, WORLD - вверх по миру. На /climb не влияет.",
                    "Fire on players and mobs with changed gravity (zones, /gravity): BODY - turned with the body, WORLD - world up.")
            .translation("gravity_climb_api.configuration.gravityFire")
            .defineEnum("gravityFire", FireUp.BODY);

    private static final ModConfigSpec.BooleanValue TURN_SCREEN_FIRE = CLIENT
            .comment("Поворачивать огонь на экране вверх по миру (при /climb; при гравитации - если выбрано WORLD). false - всегда снизу экрана.",
                    "First person: turn the fire overlay so that flames go up in the world (climbing; gravity with WORLD). false - always at the bottom.")
            .translation("gravity_climb_api.configuration.turnScreenFire")
            .define("turnScreenFire", true);

    private static final ModConfigSpec.DoubleValue PEEK_AMOUNT = CLIENT
            .comment("Shift на краю блока: насколько камера и модель наклоняются за край (0 - никак, 0.4 - около 20 градусов, 1 - около 45).",
                    "Sneaking at an edge: how far the camera leans over it (0 - not at all, 0.4 - about 20 degrees, 1 - about 45).")
            .translation("gravity_climb_api.configuration.peekAmount")
            .defineInRange("peekAmount", 0.4, 0.0, 1.0);

    private static final ModConfigSpec.BooleanValue KEEP_POSE = CLIENT
            .comment("Прыгнув со стены или потолка (/climb), лететь в том же положении до касания; false - выпрямляться сразу.",
                    "After a jump off a wall or ceiling (/climb) keep the pose until touching a surface; false - straighten up at once.")
            .translation("gravity_climb_api.configuration.keepPoseAfterJump")
            .define("keepPoseAfterJump", true);

    private static final ModConfigSpec.BooleanValue DETAILED_LOG_CLIENT = CLIENT
            .comment("Подробный лог о своём игроке: писать в latest.log строки с [Climb. Нужен, только чтобы найти ошибку.",
                    "Detailed log about your own player: write lines with [Climb to latest.log. Only needed to find a bug.")
            .translation("gravity_climb_api.configuration.detailedLogClient")
            .define("detailedLogClient", false);

    static { // раздел «камера» / section
        CLIENT.comment("Поворот камеры при лазании и смене гравитации.", "Camera turning when climbing or changing gravity.").translation("gravity_climb_api.configuration.camera").push("camera");
    }

    private static final ModConfigSpec.EnumValue<CameraComfort> CAMERA_COMFORT = CLIENT
            .comment("Защита от укачивания: NEWCOMER - новичок, самая спокойная камера; USED - привык; ASTRONAUT - космонавт, быстрая камера без сглаживания; CUSTOM - свои числа ниже.",
                    "Motion sickness protection: NEWCOMER - the calmest camera; USED - the ordinary one; ASTRONAUT - a fast camera without smoothing; CUSTOM - your own numbers below.")
            .translation("gravity_climb_api.configuration.cameraComfort")
            .defineEnum("cameraComfort", CameraComfort.USED);

    private static final ModConfigSpec.DoubleValue CAMERA_SMOOTH = CLIENT
            .comment("Только для CUSTOM. Плавность камеры в секундах: модель поворачивается сразу, камера догоняет. 0.3 - как USED, 0.5 - как NEWCOMER. 0 - без плавности, тогда действуют три числа ниже.",
                    "Only for CUSTOM. Camera smoothness in seconds: the model turns at once, the camera catches up. 0.3 - like USED, 0.5 - like NEWCOMER. 0 - no smoothness, then the three numbers below work.")
            .translation("gravity_climb_api.configuration.cameraSmooth")
            .defineInRange("cameraSmooth", 0.3, 0.0, 0.7);

    private static final ModConfigSpec.DoubleValue CAMERA_LAG = CLIENT
            .comment("Только для CUSTOM. Порог: на сколько градусов плавная камера может надолго отстать от модели (например, если идти вокруг столбика). Меньше - камера ближе к модели, но поворачивается резче.",
                    "Only for CUSTOM. The limit: by how many degrees the smooth camera may lag behind the model for long (for example, when walking around a post). Smaller - closer to the model, but sharper turns.")
            .translation("gravity_climb_api.configuration.cameraLag")
            .defineInRange("cameraLag", 45.0, 20.0, 80.0);

    private static final ModConfigSpec.DoubleValue ROTATION_FACTOR = CLIENT
            .comment("Только для CUSTOM с плавностью 0. Какую часть оставшегося угла камера и модель проходят за тик при смене поверхности: 0.1 - плавно и медленно, 1 - почти сразу.",
                    "Only for CUSTOM with smoothness 0. Part of the remaining angle the camera and the model turn per tick when the surface changes: 0.1 - slow and smooth, 1 - almost at once.")
            .translation("gravity_climb_api.configuration.cameraTurnSpeed")
            .defineInRange("cameraTurnSpeed", 0.35, 0.1, 1.0);

    private static final ModConfigSpec.DoubleValue ROTATION_MIN_DEG = CLIENT
            .comment("Только для CUSTOM с плавностью 0. Не меньше стольких градусов за тик, чтобы конец поворота не тянулся.",
                    "Only for CUSTOM with smoothness 0. At least this many degrees per tick, so that the end of the turn does not drag on.")
            .translation("gravity_climb_api.configuration.cameraTurnMin")
            .defineInRange("cameraTurnMin", 4.0, 1.0, 15.0);

    private static final ModConfigSpec.DoubleValue ROTATION_MAX_DEG = CLIENT
            .comment("Только для CUSTOM с плавностью 0. Не больше стольких градусов за тик. Если укачивает - уменьшить. При 30 поворот на 90 градусов занимает около 8 тиков (0.4 с).",
                    "Only for CUSTOM with smoothness 0. At most this many degrees per tick. Lower it if you get motion sick. With 30 a 90 degree turn takes about 8 ticks (0.4 s).")
            .translation("gravity_climb_api.configuration.cameraTurnMax")
            .defineInRange("cameraTurnMax", 30.0, 5.0, 90.0);

    private static final ModConfigSpec.DoubleValue CAMERA_CLEARANCE = CLIENT
            .comment("Сколько блоков оставлять между камерой и блоком над головой. Слишком мало - камера может просвечивать сквозь блок.",
                    "Blocks kept between the camera and a block above the head. Too small - the camera may see through the block.")
            .translation("gravity_climb_api.configuration.cameraClearance")
            .defineInRange("cameraClearance", 0.25, 0.1, 0.5);

    static {
        CLIENT.pop();
    }

    public static final ModConfigSpec CLIENT_SPEC = CLIENT.build();

    private static final ModConfigSpec.Builder SERVER = new ModConfigSpec.Builder();

    private static final ModConfigSpec.BooleanValue CLIMB_FOR_EVERYONE = SERVER
            .comment("Кто может включать лазание (/climb): true - любой игрок, false - только операторы. Выключить лазание может каждый и всегда.",
                    "Who can turn climbing on (/climb): true - any player, false - only operators. Everyone can always turn it off.")
            .translation("gravity_climb_api.configuration.climbForEveryone")
            .define("climbForEveryone", true);

    private static final ModConfigSpec.BooleanValue GRAVITY_FOR_EVERYONE = SERVER
            .comment("Кто может менять свою гравитацию (/gravity): true - любой игрок, false - только операторы. Для чужой гравитации и зон права оператора нужны всегда.",
                    "Who can change their own gravity (/gravity): true - any player, false - only operators. Changing others and zones always needs operator rights.")
            .translation("gravity_climb_api.configuration.gravityForEveryone")
            .define("gravityForEveryone", true);

    private static final ModConfigSpec.DoubleValue WALL_GRAB_DAMAGE = SERVER
            .comment("Какая доля урона от падения остаётся, если ухватился за стену (0 - без урона, 1 - весь).",
                    "Part of the fall damage left when a falling player grabs a wall (0 - none, 1 - full).")
            .translation("gravity_climb_api.configuration.wallGrabDamage")
            .defineInRange("wallGrabDamage", 0.5, 0.0, 1.0);

    private static final ModConfigSpec.IntValue WALL_GRACE_TICKS = SERVER
            .comment("Сколько тиков после прыжка со стены и переворота нет удушья в блоке и урона от удара о стену (20 = 1 секунда). От мобов, стрел и огня не защищает.",
                    "Ticks without suffocation and wall-hit damage after a jump off a wall or a flip (20 = 1 second). Does not protect from mobs, arrows, fire.")
            .translation("gravity_climb_api.configuration.wallGraceTicks")
            .defineInRange("wallGraceTicks", 10, 0, 100);

    private static final ModConfigSpec.DoubleValue MOB_REACH_UP = SERVER
            .comment("На сколько блоков выше обычного мобы достают игрока на стене или потолке (0 - как в ванилле).",
                    "How many blocks higher than usual mobs reach a player standing on a wall or ceiling (0 - vanilla).")
            .translation("gravity_climb_api.configuration.mobReachUp")
            .defineInRange("mobReachUp", 1.0, 0.0, 5.0);

    private static final ModConfigSpec.DoubleValue VINE_SPEED = SERVER
            .comment("Скорость лазания по лианам (1 - без замедления).",
                    "Speed of climbing through vines (1 - no slowdown).")
            .translation("gravity_climb_api.configuration.vineSpeed")
            .defineInRange("vineSpeed", 0.8, 0.1, 1.0);

    private static final ModConfigSpec.BooleanValue DETAILED_LOG_SERVER = SERVER
            .comment("Подробный лог мира (корабли и зоны): писать в latest.log сервера строки с [Climb. Нужен, только чтобы найти ошибку.",
                    "Detailed log of the world (ships and zones): write lines with [Climb to the server's latest.log. Only needed to find a bug.")
            .translation("gravity_climb_api.configuration.detailedLogServer")
            .define("detailedLogServer", false);

    static { // раздел «физика» / section
        SERVER.comment("Физика лазания и гравитации. Менять понемногу.", "Climbing and gravity physics. Change little by little.").translation("gravity_climb_api.configuration.physics").push("physics");
    }

    private static final ModConfigSpec.DoubleValue STICK_FORCE = SERVER
            .comment("С какой силой игрока прижимает к стене или потолку (блоков за тик в квадрате). Обычная гравитация - 0.08.",
                    "How strongly the player is pressed to a wall or ceiling (blocks per tick squared). Vanilla gravity is 0.08.")
            .translation("gravity_climb_api.configuration.stickForce")
            .defineInRange("stickForce", 0.1, 0.03, 0.3);

    private static final ModConfigSpec.DoubleValue ATTACH_GAP = SERVER
            .comment("На каком расстоянии от поверхности (в блоках) летящий игрок за неё хватается.",
                    "Distance to a surface (blocks) at which a jumping or falling player grabs it.")
            .translation("gravity_climb_api.configuration.attachGap")
            .defineInRange("attachGap", 0.06, 0.02, 0.15);

    private static final ModConfigSpec.DoubleValue DETACH_GAP = SERVER
            .comment("На каком расстоянии от поверхности (в блоках) прилипший игрок её отпускает. Слишком мало - срывается на внешних углах.",
                    "Distance to a surface (blocks) at which an attached player lets go. Too small - falls off at outer corners.")
            .translation("gravity_climb_api.configuration.detachGap")
            .defineInRange("detachGap", 0.35, 0.2, 0.6);

    private static final ModConfigSpec.DoubleValue CLIMB_PUSH_THRESHOLD = SERVER
            .comment("Чтобы залезть на стену, надо идти в неё: 0.1 - хватит идти почти вдоль стены, 0.9 - только почти прямо в неё.",
                    "To climb a wall you have to walk into it: 0.1 - almost along the wall is enough, 0.9 - only almost straight into it.")
            .translation("gravity_climb_api.configuration.climbPush")
            .defineInRange("climbPush", 0.35, 0.1, 0.9);

    private static final ModConfigSpec.IntValue JUMP_COOLDOWN = SERVER
            .comment("Сколько тиков после прыжка игрок не хватается за ту же поверхность (20 = 1 секунда).",
                    "Ticks after a jump during which the player does not grab the same surface (20 = 1 second).")
            .translation("gravity_climb_api.configuration.jumpCooldown")
            .defineInRange("jumpCooldown", 8, 3, 20);

    private static final ModConfigSpec.IntValue LIQUID_GRAB_JUMP_GRACE = SERVER
            .comment("Ухватился за стену из воды или лавы: сколько тиков прыжок ещё не отталкивает от неё (20 = 1 секунда).",
                    "After grabbing a wall from water or lava: ticks during which jumping does not push off (20 = 1 second).")
            .translation("gravity_climb_api.configuration.liquidGrabGrace")
            .defineInRange("liquidGrabGrace", 15, 0, 60);

    private static final ModConfigSpec.DoubleValue DETACH_BOX_TOLERANCE = SERVER
            .comment("Прыгнул с движущейся постройки: насколько выпрямленный хитбокс может зайти в её блоки (доля ширины игрока). Много - постройка может вытолкнуть.",
                    "After a jump off a moving structure: how deep the straightened hitbox may go into its blocks (part of the player width). Too much - the structure may push the player out.")
            .translation("gravity_climb_api.configuration.detachBoxTolerance")
            .defineInRange("detachBoxTolerance", 0.05, 0.01, 0.2);

    private static final ModConfigSpec.IntValue DETACH_WATCH_TICKS = SERVER
            .comment("Сколько тиков после прыжка с движущейся постройки ограничивать скорость, чтобы она не выстрелила игроком. 0 - выключить.",
                    "Ticks after a jump off a moving structure during which the speed is limited, so that it does not launch the player. 0 - off.")
            .translation("gravity_climb_api.configuration.detachWatchTicks")
            .defineInRange("detachWatchTicks", 10, 0, 40);

    private static final ModConfigSpec.DoubleValue DETACH_SPEED_LIMIT = SERVER
            .comment("Предел скорости прочь от стены постройки, пока работает защита от выстрела: 1 - не быстрее обычного прыжка, 2 - вдвое быстрее.",
                    "Speed limit away from the wall of a structure while launch protection works: 1 - no faster than a normal jump, 2 - twice as fast.")
            .translation("gravity_climb_api.configuration.detachSpeedLimit")
            .defineInRange("detachSpeedLimit", 1.0, 0.5, 3.0);

    private static final ModConfigSpec.DoubleValue DECK_SPIN_LIMIT = SERVER
            .comment("Прыжок с корабля Aeronautics или штуки Create: до какого вращения (градусов за тик) она везёт прыгнувшего с собой. Быстрее - отбрасывает.",
                    "A jump off an Aeronautics ship or a Create contraption: up to what spin (degrees per tick) it carries the jumper along. Faster - he is thrown off.")
            .translation("gravity_climb_api.configuration.deckSpinLimit")
            .defineInRange("deckSpinLimit", 3.0, 0.5, 90.0);

    private static final ModConfigSpec.DoubleValue SPIN_THROW = SERVER
            .comment("Насколько сильно отбрасывает при прыжке с быстро вращающейся штуки (Aeronautics или Create): 0 - прыжок ровно вверх, 1 - вся скорость вращения.",
                    "How strongly a jump off a fast spinning structure (Aeronautics or Create) throws the player: 0 - straight up, 1 - the full spinning speed.")
            .translation("gravity_climb_api.configuration.spinThrow")
            .defineInRange("spinThrow", 0.5, 0.0, 1.0);

    private static final ModConfigSpec.DoubleValue MOVING_HOLD_GAP = SERVER
            .comment("На каком расстоянии (в блоках) игрок ещё держится за движущуюся постройку. Слишком мало - срывается на её рёбрах.",
                    "Distance (blocks) at which the player still holds on to a moving structure. Too small - falls off at its edges.")
            .translation("gravity_climb_api.configuration.movingHoldGap")
            .defineInRange("movingHoldGap", 0.6, 0.35, 1.0);

    private static final ModConfigSpec.IntValue MOVING_EDGE_GRACE_TICKS = SERVER
            .comment("Поверхность постройки на миг потерялась: сколько тиков ещё держаться за прежнюю грань.",
                    "The surface of a structure is lost for a moment: ticks the player keeps holding the previous side.")
            .translation("gravity_climb_api.configuration.movingEdgeGrace")
            .defineInRange("movingEdgeGrace", 4, 0, 10);

    private static final ModConfigSpec.DoubleValue GRAVITY_VOID_HEIGHT = SERVER
            .comment("Гравитация вверх: выше этой высоты (Y) игрока бьёт пустота, чтобы он не падал в небо бесконечно.",
                    "Gravity up: above this height (Y) the void hurts the player, so that he does not fall into the sky forever.")
            .translation("gravity_climb_api.configuration.voidHeight")
            .defineInRange("voidHeight", 3200.0, 512.0, 100000.0);

    private static final ModConfigSpec.DoubleValue GRAVITY_VOID_FALL = SERVER
            .comment("Гравитация вбок: через сколько блоков падения без остановки игрока начинает бить пустота.",
                    "Sideways gravity: after this many blocks of falling without a stop the void starts to hurt the player.")
            .translation("gravity_climb_api.configuration.voidFall")
            .defineInRange("voidFall", 3200.0, 256.0, 100000.0);

    static {
        SERVER.pop();
    }

    public static final ModConfigSpec SERVER_SPEC = SERVER.build();

    /**
     * Значение или, пока файл ещё не прочитан (главное меню, вход в мир), - обычное.
     * The value or, while the file is not read yet (main menu, entering a world), the default one.
     */
    private static <T> T value(ModConfigSpec spec, ModConfigSpec.ConfigValue<T> v) {
        return spec.isLoaded() ? v.get() : v.getDefault();
    }

    /**
     * Поворачивать ли огонь на экране (вид от первого лица).
     * Whether to turn the fire on the screen (first person).
     */
    public static boolean turnScreenFire() {
        return value(CLIENT_SPEC, TURN_SCREEN_FIRE);
    }

    /**
     * Shift на краю: доля наклона за край.
     * Sneaking at an edge: how far to lean over it.
     */
    public static double peekAmount() {
        return value(CLIENT_SPEC, PEEK_AMOUNT);
    }

    /**
     * Прыгнув со стены (/climb), лететь в том же положении.
     * After a wall jump (/climb) keep flying in the same pose.
     */
    public static boolean keepPoseAfterJump() {
        return value(CLIENT_SPEC, KEEP_POSE);
    }

    /** Подробный лог о своём игроке. / Detailed log about your own player. */
    public static boolean detailedLogClient() {
        return value(CLIENT_SPEC, DETAILED_LOG_CLIENT);
    }

    /** Подробный лог мира: корабли и зоны. / Detailed log of the world: ships and zones. */
    public static boolean detailedLogServer() {
        return value(SERVER_SPEC, DETAILED_LOG_SERVER);
    }

    /**
     * Может ли любой игрок включать лазание командой /climb (иначе - только операторы).
     * Whether any player can turn climbing on with /climb (otherwise only operators).
     */
    public static boolean climbForEveryone() {
        return value(SERVER_SPEC, CLIMB_FOR_EVERYONE);
    }

    /**
     * Может ли любой игрок менять свою гравитацию командой /gravity (иначе - только операторы).
     * Whether any player can change their own gravity with /gravity (otherwise only operators).
     */
    public static boolean gravityForEveryone() {
        return value(SERVER_SPEC, GRAVITY_FOR_EVERYONE);
    }

    /**
     * Ухватился за стену в падении: доля урона.
     * Grabbed a wall while falling: part of the damage left.
     */
    public static float wallGrabDamage() {
        return value(SERVER_SPEC, WALL_GRAB_DAMAGE).floatValue();
    }

    /**
     * Тики без удушья и урона о стену после прыжка и переворота.
     * Ticks without suffocation and wall-hit damage after a jump or a flip.
     */
    public static int wallGraceTicks() {
        return value(SERVER_SPEC, WALL_GRACE_TICKS);
    }

    /**
     * На сколько блоков выше мобы достают игрока на стене.
     * How many blocks higher mobs reach a player on a wall.
     */
    public static double mobReachUp() {
        return value(SERVER_SPEC, MOB_REACH_UP);
    }

    /**
     * Скорость на лианах.
     * Speed on vines.
     */
    public static float vineSpeed() {
        return value(SERVER_SPEC, VINE_SPEED).floatValue();
    }

    /**
     * Огонь при изменённой гравитации - вместе с телом?
     * Fire with changed gravity - together with the body?
     */
    public static boolean fireWithBody() {
        return value(CLIENT_SPEC, GRAVITY_FIRE) == FireUp.BODY;
    }

    /** Выбранная защита от укачивания. / The chosen motion sickness protection. */
    public static CameraComfort cameraComfort() {
        return value(CLIENT_SPEC, CAMERA_COMFORT);
    }

    /** Плавность камеры в секундах, 0 - выключена. / Camera smoothness in seconds, 0 - off. */
    public static float cameraSmooth() {
        CameraComfort c = cameraComfort();
        return c == CameraComfort.CUSTOM ? value(CLIENT_SPEC, CAMERA_SMOOTH).floatValue() : c.smooth;
    }

    /** Порог отставания плавной камеры в градусах. / The lag limit of the smooth camera in degrees. */
    public static float cameraLag() {
        CameraComfort c = cameraComfort();
        return c == CameraComfort.CUSTOM ? value(CLIENT_SPEC, CAMERA_LAG).floatValue() : c.lag;
    }

    /** Скорость поворота камеры. / Camera turn speed. */
    public static float cameraTurnSpeed() {
        return cameraComfort() == CameraComfort.CUSTOM ? value(CLIENT_SPEC, ROTATION_FACTOR).floatValue() : 0.35F;
    }

    /** Поворот камеры: минимум за тик. / Camera turn: minimum per tick. */
    public static float cameraTurnMin() {
        return cameraComfort() == CameraComfort.CUSTOM ? value(CLIENT_SPEC, ROTATION_MIN_DEG).floatValue() : 4.0F;
    }

    /** Поворот камеры: максимум за тик. / Camera turn: maximum per tick. */
    public static float cameraTurnMax() {
        return cameraComfort() == CameraComfort.CUSTOM ? value(CLIENT_SPEC, ROTATION_MAX_DEG).floatValue() : 30.0F;
    }

    /** Отступ камеры от блока над головой. / Camera distance to a block above. */
    public static float cameraClearance() {
        return value(CLIENT_SPEC, CAMERA_CLEARANCE).floatValue();
    }

    /** Сила прижатия к поверхности. / Force that holds to a surface. */
    public static double stickForce() {
        return value(SERVER_SPEC, STICK_FORCE);
    }

    /** С какого расстояния хвататься. / Grab distance. */
    public static double attachGap() {
        return value(SERVER_SPEC, ATTACH_GAP);
    }

    /** На каком расстоянии отпускать. / Release distance. */
    public static double detachGap() {
        return value(SERVER_SPEC, DETACH_GAP);
    }

    /** Насколько прямо идти в стену. / How directly to walk into a wall. */
    public static double climbPush() {
        return value(SERVER_SPEC, CLIMB_PUSH_THRESHOLD);
    }

    /** До какого вращения корабль везёт прыгнувшего (градусов за тик). / Up to what spin a ship carries the jumper (degrees per tick). */
    public static double deckSpinLimit() {
        return value(SERVER_SPEC, DECK_SPIN_LIMIT);
    }

    /** Насколько отбрасывает с вращающейся штуки (0-1). / How strongly a spinning structure throws off (0-1). */
    public static double spinThrow() {
        return value(SERVER_SPEC, SPIN_THROW);
    }

    /** Пауза прилипания после прыжка (тики). / No grabbing after a jump (ticks). */
    public static int jumpCooldown() {
        return value(SERVER_SPEC, JUMP_COOLDOWN);
    }

    /** Не отталкиваться после воды (тики). / No push-off after water (ticks). */
    public static int liquidGrabGrace() {
        return value(SERVER_SPEC, LIQUID_GRAB_JUMP_GRACE);
    }

    /** Постройки: допуск хитбокса при прыжке. / Structures: hitbox tolerance on a jump. */
    public static double detachBoxTolerance() {
        return value(SERVER_SPEC, DETACH_BOX_TOLERANCE);
    }

    /** Постройки: защита от выстрела (тики). / Structures: launch protection (ticks). */
    public static int detachWatchTicks() {
        return value(SERVER_SPEC, DETACH_WATCH_TICKS);
    }

    /** Постройки: предел скорости прыжка. / Structures: jump speed limit. */
    public static double detachSpeedLimit() {
        return value(SERVER_SPEC, DETACH_SPEED_LIMIT);
    }

    /** Постройки: расстояние удержания. / Structures: hold distance. */
    public static double movingHoldGap() {
        return value(SERVER_SPEC, MOVING_HOLD_GAP);
    }

    /** Постройки: удержание на ребре (тики). / Structures: hold at an edge (ticks). */
    public static int movingEdgeGrace() {
        return value(SERVER_SPEC, MOVING_EDGE_GRACE_TICKS);
    }

    /** Высота пустоты в небе. / Height of the void in the sky. */
    public static double voidHeight() {
        return value(SERVER_SPEC, GRAVITY_VOID_HEIGHT);
    }

    /** Пустота при падении вбок. / Void when falling sideways. */
    public static double voidFall() {
        return value(SERVER_SPEC, GRAVITY_VOID_FALL);
    }
}
