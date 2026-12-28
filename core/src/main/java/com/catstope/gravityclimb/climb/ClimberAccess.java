package com.catstope.gravityclimb.climb;

/**
 * «Утиный» интерфейс: миксин PlayerMixin добавляет его в класс Player,
 * чтобы у каждого игрока было своё ClimbState (данные лазания).
 * A "duck" interface: PlayerMixin adds it to the Player class, so that every player has a ClimbState (climbing data) of his
 * own.
 */
public interface ClimberAccess {
    /**
     * Вернуть данные лазания этого игрока (создаются при первом обращении).
     * Return the climbing data of this player (created on the first call).
     */
    ClimbState gravityApiCat$getClimbState();
}
