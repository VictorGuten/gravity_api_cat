package com.catstope.gravityclimb.api;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.network.ClimbNetwork;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Публичный API Gravity Climb для других модов (предметы, зелья, блоки, измерения со своей гравитацией...).
 * Public API of Gravity Climb for other mods (items, potions, blocks, dimensions with their own gravity...).
 *
 * Менять состояние - только на сервере, через методы с ServerPlayer: они сразу рассылают изменения клиентам.
 * Читать можно на обеих сторонах. Гравитация и лазание сохраняются в файле игрока и остаются после смерти.
 *
 * Change state on the server only (methods taking ServerPlayer send the change to the clients right away).
 * Reading works on both sides. Gravity and climbing are saved with the player and survive death.
 *
 * Пример / example:
 * <pre>{@code
 * GravityClimbAPI.setGravity(serverPlayer, Direction.UP);   // walk on the ceiling
 * GravityClimbAPI.setGravityStrength(serverPlayer, 0.165);  // Moon gravity
 * GravityClimbAPI.setClimbingEnabled(serverPlayer, true);   // spider climbing on top of that
 * }</pre>
 */
public final class GravityClimbAPI {
    private GravityClimbAPI() {}

    // ------------------------------------------------------------------------------------------
    // гравитация / gravity

    /**
     * Куда тянет игрока (DOWN - обычная гравитация). / Where the player is pulled (DOWN = vanilla).
     */
    public static Direction getGravity(Player player) {
        return ClimbLogic.state(player).gravity;
    }

    /**
     * Задать, куда тянет игрока (одна из 6 осей), и разослать клиентам. Поворот камеры и хитбокса плавный.
     * Set where the player is pulled (one of the 6 axes) and send it to the clients. The camera turns smoothly.
     */
    public static void setGravity(ServerPlayer player, Direction gravity) {
        // в зоне гравитации меняется только своя: она подействует на выходе из зоны / inside a zone it applies after leaving
        if (gravity != null && GravityLogic.setOwnGravity(player, gravity)) {
            ClimbNetwork.broadcastMode(player);
        }
    }

    /**
     * Вернуть обычную гравитацию вниз (сила не меняется). / Back to normal downward gravity (strength unchanged).
     */
    public static void resetGravity(ServerPlayer player) {
        setGravity(player, Direction.DOWN);
    }

    /**
     * «Верх» по гравитации в мире (единичный вектор). / The "up" of the player's gravity in world space (unit vector).
     */
    public static Vec3 getGravityUp(Player player) {
        return ClimbLogic.state(player).gravityUp();
    }

    /**
     * Сила гравитации: 1 - обычная, 0.165 - Луна, 2.5 - Юпитер. / Gravity strength: 1 = normal, 0.165 = Moon.
     */
    public static double getGravityStrength(Player player) {
        return GravityLogic.getStrength(player);
    }

    /**
     * Задать силу гравитации (от 0 до 10). Работает через атрибут minecraft:gravity (модификатор
     * gravity_climb_api:strength), который игра сама отправляет клиенту.
     * Set the gravity strength (0 to 10). Implemented as a modifier of the minecraft:gravity attribute.
     */
    public static void setGravityStrength(ServerPlayer player, double strength) {
        GravityLogic.setStrength(player, strength);
        if (ClimbLogic.state(player).zone != null) {
            ClimbNetwork.broadcastMode(player); // в зоне: клиенту нужна своя сила для выхода / needed on leaving the zone
        }
    }

    // ------------------------------------------------------------------------------------------
    // гравитация сущностей / entity gravity (items, projectiles, TNT, falling blocks, minecarts...)

    /** Поддерживает ли сущность другую гравитацию (летающие, водные мобы и боссы - пока нет). / Does this entity support custom gravity. */
    public static boolean supportsGravity(net.minecraft.world.entity.Entity entity) {
        return entity instanceof Player || com.catstope.gravityclimb.zone.GravityField.supports(entity);
    }

    /** Куда сейчас тянет сущность (с учётом зон). / Where the entity is pulled right now (zones included). */
    public static Direction getEntityGravity(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof Player p) {
            return getGravity(p);
        }
        com.catstope.gravityclimb.zone.GravityField.Pull pull = com.catstope.gravityclimb.zone.GravityField.of(entity);
        return pull == null ? Direction.DOWN : pull.direction();
    }

    /** Сила гравитации сущности сейчас (с учётом зон). / Its gravity strength right now (zones included). */
    public static double getEntityGravityStrength(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof Player p) {
            return getGravityStrength(p);
        }
        com.catstope.gravityclimb.zone.GravityField.Pull pull = com.catstope.gravityclimb.zone.GravityField.of(entity);
        return pull == null ? 1.0 : pull.strength();
    }

    /**
     * Сервер: задать сущности свою гравитацию (DOWN и 1 - обычная). Сохраняется; внутри зоны главнее зона.
     * Возвращает false, если сущность не поддерживается.
     * Server: give the entity its own gravity (DOWN and 1 = normal). Saved; a zone overrides it. False if unsupported.
     */
    public static boolean setEntityGravity(net.minecraft.world.entity.Entity entity, Direction direction, double strength) {
        if (entity instanceof ServerPlayer p) {
            setGravity(p, direction);
            setGravityStrength(p, strength);
            return true;
        }
        if (!com.catstope.gravityclimb.zone.GravityField.supports(entity)) {
            return false;
        }
        com.catstope.gravityclimb.zone.GravityField.setOwn(entity, direction, strength);
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // зоны гравитации / gravity zones

    /**
     * Добавить или заменить (по имени) зону гравитации. saved = false - временная, до перезапуска мира (артефакты, мины...).
     * Add or replace (by name) a gravity zone. saved = false: temporary, gone after a restart (artifacts, traps...).
     */
    public static void addZone(net.minecraft.server.level.ServerLevel level, com.catstope.gravityclimb.zone.GravityZone zone, boolean saved) {
        com.catstope.gravityclimb.zone.GravityZones.put(level, zone, !saved);
    }

    /** Удалить зону / Remove a zone. Returns false if there is none with this name. */
    public static boolean removeZone(net.minecraft.server.level.ServerLevel level, String name) {
        return com.catstope.gravityclimb.zone.GravityZones.remove(level, name);
    }

    /** Все зоны измерения / All zones of this dimension. */
    public static java.util.List<com.catstope.gravityclimb.zone.GravityZone> getZones(net.minecraft.server.level.ServerLevel level) {
        return java.util.List.copyOf(com.catstope.gravityclimb.zone.GravityZones.of(level).all());
    }

    /** Имя зоны, в которой игрок, или null (только сервер) / The zone the player is in, or null (server only). */
    public static String getZone(ServerPlayer player) {
        return ClimbLogic.state(player).zone;
    }

    // ------------------------------------------------------------------------------------------
    // лазание / climbing

    /**
     * Включено ли лазание по стенам и потолку (/climb). / Is wall and ceiling climbing switched on (/climb).
     */
    public static boolean isClimbingEnabled(Player player) {
        return ClimbLogic.state(player).enabled;
    }

    /**
     * Включить или выключить лазание и разослать клиентам. / Switch climbing on or off and send it to the clients.
     */
    public static void setClimbingEnabled(ServerPlayer player, boolean enabled) {
        ClimbLogic.setEnabled(player, enabled);
        ClimbNetwork.broadcastMode(player);
    }

    /**
     * Стоит ли игрок сейчас на поверхности через механизм мода (стена, потолок или пол своей гравитации).
     * Is the player standing on a surface through this mod right now (wall, ceiling or the floor of its gravity).
     */
    public static boolean isAttached(Player player) {
        ClimbState s = ClimbLogic.state(player);
        return s.active() && s.attached;
    }

    /**
     * Нормаль поверхности, на которой стоит игрок (без поверхности - «верх» его гравитации).
     * Normal of the surface the player stands on (without one: the "up" of its gravity).
     */
    public static Vec3 getSurfaceNormal(Player player) {
        ClimbState s = ClimbLogic.state(player);
        return s.attached ? s.surfaceNormal : s.gravityUp();
    }

    /**
     * Куда сейчас смотрит «верх» игрока (его голова) с учётом плавного поворота камеры.
     * Where the player's "up" (its head) points right now, including the smooth camera turn.
     */
    public static Vec3 getUp(Player player) {
        return ClimbLogic.state(player).up();
    }
}
