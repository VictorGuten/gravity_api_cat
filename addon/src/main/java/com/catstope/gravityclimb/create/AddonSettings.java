package com.catstope.gravityclimb.create;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 29.12: настройки аддона. Меняются на ходу: в игре (Моды - Gravity Climb: Create & Aeronautics - Настройки, зайдя в мир) или в файле
 * config/gravity_climb_create-server.toml. Это правила мира: их задаёт сервер. Раньше лежали в config/gravity_climb_ships.json, теперь
 * тот файл не читается. У каждого числа есть пределы: число за пределом NeoForge сам заменяет обычным или ближайшим.
 *
 * The addon's settings. Changed on the fly: in the game (Mods - Gravity Climb: Create & Aeronautics - Config, inside a world) or in the
 * file config/gravity_climb_create-server.toml. These are world rules: the server sets them. They used to be in
 * config/gravity_climb_ships.json, that file is not read any more. Each number has limits: NeoForge corrects a number outside them.
 */
public final class AddonSettings {
    private AddonSettings() {}

    private static final ModConfigSpec.Builder SERVER = new ModConfigSpec.Builder();

    static {
        SERVER.comment("Зоны гравитации и корабли Sable.", "Gravity zones and Sable ships.")
                .translation("gravity_climb_create.configuration.ships").push("ships");
    }

    private static final ModConfigSpec.BooleanValue ENABLED = SERVER
            .comment("Тянут ли зоны гравитации сами корабли и конструкции Sable. Игроков на них зона тянет в любом случае.",
                    "Whether gravity zones pull Sable ships and structures themselves. Players on them are pulled in any case.")
            .translation("gravity_climb_create.configuration.enabled")
            .define("enabled", true);

    private static final ModConfigSpec.BooleanValue HOLD = SERVER
            .comment("Конструкция, которую зона прижимает к стене, не сползает вниз по миру.",
                    "A structure that a zone presses to a wall does not creep down the world.")
            .translation("gravity_climb_create.configuration.hold")
            .define("hold", true);

    private static final ModConfigSpec.DoubleValue REST = SERVER
            .comment("Медленнее этой скорости (блоков в секунду) конструкция на стене зоны стоит на месте. 0 - выключить. Если пропадают слабые удары - уменьшить.",
                    "Slower than this speed (blocks per second) a structure on a zone wall stands still. 0 - off. If weak hits get lost, decrease it.")
            .translation("gravity_climb_create.configuration.rest")
            .defineInRange("rest", 0.1, 0.0, 1.0);

    private static final ModConfigSpec.DoubleValue FORCE = SERVER
            .comment("Множитель тяги зоны: 1 - по расчёту, 0.5 - вдвое слабее.",
                    "The multiplier of the zone pull: 1 - as computed, 0.5 - half as strong.")
            .translation("gravity_climb_create.configuration.force")
            .defineInRange("force", 1.0, 0.0, 5.0);

    private static final ModConfigSpec.DoubleValue BEFORE = SERVER
            .comment("При силе зоны 0 корабль должен висеть: всплывает - уменьшить, тонет - увеличить.",
                    "At zone strength 0 a ship must hang: floats up - decrease, sinks - increase.")
            .translation("gravity_climb_create.configuration.before")
            .defineInRange("before", 0.5, 0.0, 1.0);

    private static final ModConfigSpec.DoubleValue GRAVITY = SERVER
            .comment("Блоков в секунду за секунду. Менять, только если датапак изменил гравитацию Sable: поставить то же число.",
                    "Blocks per second squared. Change only if a datapack changed the gravity of Sable: put the same number.")
            .translation("gravity_climb_create.configuration.gravity")
            .defineInRange("gravity", 11.0, 0.0, 100.0);

    private static final ModConfigSpec.DoubleValue DRAG = SERVER
            .comment("universal_drag. Менять, только если датапак изменил его: поставить то же число.",
                    "universal_drag. Change only if a datapack changed it: put the same number.")
            .translation("gravity_climb_create.configuration.drag")
            .defineInRange("drag", 0.09, 0.0, 10.0);

    static {
        SERVER.pop();
    }

    public static final ModConfigSpec SERVER_SPEC = SERVER.build();

    /** Значение или, пока файл ещё не прочитан, - обычное. / The value or, while the file is not read yet, the default one. */
    private static <T> T value(ModConfigSpec.ConfigValue<T> v) {
        return SERVER_SPEC.isLoaded() ? v.get() : v.getDefault();
    }

    /** Настройки зон и кораблей одним снимком: внутри шага физики они не меняются. / The settings of zones and ships as one snapshot: they do not change within a physics step. */
    public record Ships(boolean enabled, boolean hold, double rest, double force, double before, double gravity, double drag) {}

    public static Ships ships() {
        return new Ships(value(ENABLED), value(HOLD), value(REST), value(FORCE), value(BEFORE), value(GRAVITY), value(DRAG));
    }
}
