package com.catstope.gravityclimb.climb;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 27.12 (0.9.32, идея автора): подробный лог мода по команде /climb debug, обычно он выключен. Включается до выхода из игры.
 * Строки игрока (прыжок с палубы) пишет его клиент, строки о кораблях - сервер. На сервере их включает только оператор или хозяин
 * мира, иначе любой игрок мог бы засорить лог. Ошибки и предупреждения сюда не относятся: они пишутся всегда.
 *
 * The mod's detailed log, turned on by the /climb debug command (the author's idea), normally it is off. Stays on until the game is closed.
 * The player's lines (a jump off a deck) are written by his client, the lines about ships - by the server. On the server only an operator
 * or the world's owner turns them on, otherwise any player could litter the log. Errors and warnings are not a part of this: they are
 * always written.
 */
public final class DebugLog {
    private DebugLog() {}

    private static volatile boolean client;
    private static volatile boolean server;
    /** Кто из игроков включил подробный лог. / Which players have turned the detailed log on. */
    private static final Set<UUID> PLAYERS = ConcurrentHashMap.newKeySet();

    /** Писать ли подробные строки на этой стороне. / Whether to write detailed lines on this side. */
    public static boolean on(boolean clientSide) {
        return clientSide ? client : server;
    }

    /** Клиент получил ответ сервера на команду. / The client received the server's answer to the command. */
    public static void setClient(boolean value) {
        client = value;
    }

    /**
     * Сервер: переключить для игрока. trusted - оператор или хозяин мира. Возвращает, включено ли теперь.
     * Server: toggle for a player. trusted - an operator or the world's owner. Returns whether it is on now.
     */
    public static boolean toggle(UUID player, boolean trusted) {
        boolean now = PLAYERS.add(player) || !PLAYERS.remove(player);
        if (trusted) {
            server = now;
        }
        return now;
    }
}
