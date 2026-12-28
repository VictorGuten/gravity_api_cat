package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.Settings;

/**
 * Подробный лог мода (идея автора), обычно он выключен. Включается в настройках мода, галочками «Подробный лог»: личная - для строк
 * игрока (прыжок с палубы), в правилах мира - для строк сервера (корабли). Ошибки и предупреждения сюда не относятся: они
 * пишутся всегда.
 *
 * The mod's detailed log (the author's idea), normally it is off. Turned on in the mod settings with the "Detailed log" checkboxes:
 * the personal one is for the player's lines (a jump off a deck), the one in the world rules is for the server's lines (ships).
 * Errors and warnings are not a part of this: they are always written.
 */
public final class DebugLog {
    private DebugLog() {}

    /** Писать ли подробные строки на этой стороне. / Whether to write detailed lines on this side. */
    public static boolean on(boolean clientSide) {
        return clientSide ? Settings.detailedLogClient() : Settings.detailedLogServer();
    }
}
