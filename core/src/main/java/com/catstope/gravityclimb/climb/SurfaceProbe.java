package com.catstope.gravityclimb.climb;

import java.util.function.Consumer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Источник коллизий вокруг игрока. Вся логика лазания спрашивает блоки только через него,
 * чтобы позже можно было добавить корабли Sable / Create Aeronautics своей реализацией.
 * The source of collisions around the player. All climbing logic asks for blocks only through it, so that other sources
 * (such as ships) can be added with their own implementation.
 */
public interface SurfaceProbe {
    /**
     * Передать в out все коробки коллизий (в мировых координатах), пересекающие area.
     * Pass to "out" all collision boxes (in world coordinates) that intersect "area".
     */
    void collect(Player player, AABB area, Consumer<AABB> out);

    /**
     * Обычный мир: коллизии блоков из level.getBlockCollisions().
     * 20.12 (шаг 2): без блоков, заменённых «виртуальной» поверхностью (ступеньки наклонной ленты Create).
     * The normal world: block collisions from level.getBlockCollisions(), without blocks replaced by a "virtual" surface
     * (the steps of a sloped Create belt).
     */
    SurfaceProbe VANILLA = (player, area, out) -> MovingSurfaces.worldBoxes(player, area, out);
}
