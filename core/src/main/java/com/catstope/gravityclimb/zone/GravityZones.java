package com.catstope.gravityclimb.zone;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.network.ClimbNetwork;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * Зоны гравитации одного измерения (сервер). Обычные лежат в файле мира, временные (для других модов) - только в памяти.
 * 25.12: какая зона действует на игрока, каждый тик решают и сервер, и его клиент одним и тем же расчётом (pickFor) по центру
 * кубика у ног. Остальные сущности - GravityField. Список зон получают все игроки измерения.
 * Gravity zones of one dimension (server). Ordinary ones lie in the world file, temporary ones (for other mods) - only in
 * memory. Which zone acts on a player is decided every tick by both the server and his client with the very same computation
 * (pickFor) from the centre of the foot cube. Other entities - GravityField. All players of the dimension receive the list
 * of zones.
 */
public final class GravityZones extends SavedData {
    private static final String FILE = "gravity_climb_zones";
    /**
     * Только что вышел: обратно в ту же зону впускаем, лишь если зашёл глубже этого (доля роста), - чтобы на краю не дёргало.
     * Has just left: let back into the same zone only if he went deeper than this (share of the height), so that it does not
     * twitch at the edge.
     */
    private static final double BACK_DEPTH = 0.25;
    /**
     * ...в течение стольких тиков. Сам выход - сразу на границе.
     * ...for this many ticks. Leaving itself happens right at the border.
     */
    public static final int BACK_TICKS = 5;

    private final Map<String, GravityZone> saved = new LinkedHashMap<>();
    private final Map<String, GravityZone> temporary = new LinkedHashMap<>();

    public static GravityZones of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(GravityZones::new, GravityZones::load), FILE);
    }

    private static GravityZones load(CompoundTag tag, HolderLookup.Provider registries) {
        GravityZones zones = new GravityZones();
        for (Tag t : tag.getList("Zones", Tag.TAG_COMPOUND)) {
            GravityZone z = GravityZone.load((CompoundTag) t);
            zones.saved.put(z.name(), z);
        }
        return zones;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        saved.values().forEach(z -> list.add(z.save()));
        tag.put("Zones", list);
        return tag;
    }

    // ------------------------------------------------------------------------------------------
    // список зон
    // list of zones

    /**
     * Все зоны измерения (временная заменяет сохранённую с тем же именем).
     * All zones of the dimension (a temporary one replaces a saved one with the same name).
     */
    public Collection<GravityZone> all() {
        if (temporary.isEmpty()) {
            return Collections.unmodifiableCollection(saved.values());
        }
        Map<String, GravityZone> both = new LinkedHashMap<>(saved);
        both.putAll(temporary);
        return both.values();
    }

    public GravityZone get(String name) {
        GravityZone z = temporary.get(name);
        return z != null ? z : saved.get(name);
    }

    /**
     * Добавить или заменить зону с этим именем.
     * Add or replace the zone with this name.
     */
    public static void put(ServerLevel level, GravityZone zone, boolean temporary) {
        GravityZones zones = of(level);
        if (temporary) {
            zones.temporary.put(zone.name(), zone);
        } else {
            zones.saved.put(zone.name(), zone);
            zones.setDirty();
        }
        sendToAll(level);
    }

    /**
     * Удалить зону. Возвращает false, если такой нет.
     * Remove a zone. Returns false if there is none.
     */
    public static boolean remove(ServerLevel level, String name) {
        GravityZones zones = of(level);
        boolean temp = zones.temporary.remove(name) != null;
        boolean kept = zones.saved.remove(name) != null;
        if (kept) {
            zones.setDirty();
        }
        if (temp || kept) {
            sendToAll(level);
        }
        return temp || kept;
    }

    /**
     * Изменить существующую: временную - временно, сохранённую - в файле мира.
     * Change an existing zone: a temporary one - temporarily, a saved one - in the world file.
     */
    public static void replace(ServerLevel level, GravityZone zone) {
        put(level, zone, of(level).temporary.containsKey(zone.name()));
    }

    // ------------------------------------------------------------------------------------------
    // действие на игрока
    // acting on a player

    /**
     * Сервер, каждый тик игрока: вошёл в зону, вышел или зону изменили.
     * Server, every tick of a player: entered a zone, left it, or the zone was changed.
     */
    public static void tick(ServerPlayer p) {
        ClimbState s = ClimbLogic.state(p);
        Collection<GravityZone> all = of(p.serverLevel()).all();
        if (all.isEmpty() && s.zone == null) {
            return;
        }
        if (GravityLogic.applyZone(p, pickFor(p, all))) {
            ClimbNetwork.broadcastMode(p);
        }
    }

    /**
     * Зона, действующая на игрока. Точка - центр кубика у ног: при повороте хитбокса она остаётся на месте, поэтому сам
     * поворот не выносит игрока за границу и не заносит обратно.
     * The zone acting on the player. The point is the centre of the foot cube: it stays in place when the hitbox turns, so
     * the turn itself does not carry the player over the border or back.
     */
    static GravityZone pickFor(Player p, Collection<GravityZone> all) {
        ClimbState s = ClimbLogic.state(p);
        return p.isSpectator() || all.isEmpty() ? null
                : pick(all, ClimbLogic.anchor(p), s.zone, s.leftZoneTicks > 0 ? s.leftZone : null, p.getBbHeight() * BACK_DEPTH);
    }

    /**
     * Зона, действующая в точке.
     * The zone acting at the point.
     */
    static GravityZone pick(Collection<GravityZone> all, Vec3 at) {
        return pick(all, at, null, null, 0.0);
    }

    /**
     * current - в какой сейчас (главнее при равенстве), left - из какой только что вышел (впускать с глубины depth).
     * current - the one he is in now (wins when equal), left - the one he has just left (let in from the depth depth).
     */
    private static GravityZone pick(Collection<GravityZone> all, Vec3 at, String current, String left, double depth) {
        GravityZone best = null;
        for (GravityZone z : all) {
            boolean mine = z.name().equals(current);
            if (z.contains(at, z.name().equals(left) ? -depth : 0.0)
                    && (best == null || z.beats(best) || (mine && !best.beats(z)))) {
                best = z;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------------------------------
    // показ границ
    // showing the borders

    /**
     * Включить или выключить игроку показ зон.
     * Turn showing zones on or off for the player.
     */
    public static void setShown(ServerPlayer p, boolean shown) {
        ClimbLogic.state(p).showZones = shown;
        sendTo(p);
    }

    /**
     * Отправить игроку зоны его измерения: клиенту они нужны и для показа, и для расчёта.
     * Send the player the zones of his dimension: the client needs them both for showing and for computing.
     */
    public static void sendTo(ServerPlayer p) {
        ClimbNetwork.sendZones(p, ClimbLogic.state(p).showZones, of(p.serverLevel()).all());
    }

    private static void sendToAll(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            sendTo(p);
        }
    }
}
