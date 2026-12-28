package com.catstope.gravityclimb.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * 26.12: рука от первого лица. Игра держит у руки свой, чуть отстающий поворот (yBob) и по разнице с взглядом покачивает её.
 * На вращающейся постройке мод каждый тик прибавляет к взгляду поворот постройки, а рука этого не знала и дрожала (видео
 * автора). Поворачиваем её на столько же. Отдельный класс - потому что LocalPlayer есть только на клиенте.
 * The first-person hand. The game keeps its own slightly lagging turn for the hand (yBob) and sways it by the difference with
 * the look. On a spinning structure the mod adds the structure's turn to the look every tick, while the hand did not know
 * about it and trembled (the author's video). We turn it by the same amount. A separate class - because LocalPlayer exists
 * only on the client.
 */
public final class HandSway {
    private HandSway() {}

    /**
     * Зажат ли у своего игрока прыжок (для лога DeckJump).
     * Whether the local player holds jump (for the DeckJump log).
     */
    public static boolean jumpHeld(Player p) {
        return p instanceof LocalPlayer local && local.input != null && local.input.jumping;
    }

    /**
     * Взгляд повернули на -deg градусов не мышью - повернуть и руку.
     * The look was turned by -deg degrees not by the mouse - turn the hand too.
     */
    public static void turned(Player p, float deg) {
        if (p instanceof LocalPlayer local) {
            local.yBob -= deg;
            local.yBobO -= deg;
        }
    }
}
