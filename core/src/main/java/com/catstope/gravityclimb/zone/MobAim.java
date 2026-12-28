package com.catstope.gravityclimb.zone;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * 25.12: куда мобам идти и смотреть, если игрок стоит не на обычном полу: на уровень его глаз, а не к точке ног.
 * Where mobs walk and look if the player does not stand on an ordinary floor: to the level of his eyes, not to the feet
 * point.
 */
public final class MobAim {
    private MobAim() {}

    /**
     * Цель на стене или потолке: игрок с повёрнутым хитбоксом или моб со своей гравитацией.
     * The target is on a wall or ceiling: a player with a turned hitbox or a mob with its own gravity.
     */
    public static boolean turned(Entity target) {
        return up(target) != Direction.UP;
    }

    /**
     * «Верх» игрока или моба.
     * The "up" of a player or a mob.
     */
    public static Direction up(Entity e) {
        if (e instanceof Player p) {
            return ClimbLogic.state(p).boxAxis;
        }
        Direction up = VehicleGravity.up(e);
        return up == null ? Direction.UP : up;
    }

    /**
     * Блок, к которому идёт моб. Точка ног на стене лежит на грани и часто попадает внутрь стены, а от сплошного блока ваниль ищет
     * место выше - моб уходил на крышу. Берём блок у глаз (ваниль сама спустится от него до пола), а если он занят - у ступней.
     * The block a mob walks to. On a wall the feet point lies on the face and often gets inside the wall, and from a solid
     * block vanilla looks for a place higher up - the mob went off to the roof. We take the block at the eyes (vanilla goes
     * down from it to the floor by itself), and if it is occupied - at the feet.
     */
    public static BlockPos walkTarget(Entity target, BlockPos vanilla) {
        if (!turned(target)) {
            return vanilla;
        }
        BlockPos eyes = BlockPos.containing(target.getEyePosition());
        return target.level().getBlockState(eyes).getCollisionShape(target.level(), eyes).isEmpty() ? eyes
                : BlockPos.containing(target instanceof Player p ? ClimbLogic.anchor(p) : target.getBoundingBox().getCenter());
    }
}
