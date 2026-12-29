package com.catstope.gravityclimb.create.sable;

import com.catstope.gravityclimb.create.GravityClimbCreate;
import java.lang.reflect.Field;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3d;

/**
 * 29.12: «унаследованная скорость» Sable. Когда игрок сходит с движущейся постройки, Sable запоминает её скорость в поле игрока
 * sable$inheritedVelocity и сам прибавляет её к каждому шагу, пока игрок не приземлится. Что игрок висит на стене, Sable не знает:
 * после вращающейся постройки его бесконечно тянуло вбок, а отцепившись от второй постройки, он улетал. Обнуляем это поле, когда
 * игрок ухватился. Найдено ловушкой в логе (идея автора): значение поля совпало с тягой. Поля нет - пишем в лог и не трогаем.
 *
 * Sable's "inherited velocity". When the player leaves a moving structure, Sable remembers its speed in the player's field
 * sable$inheritedVelocity and adds it to every step by itself until the player lands. Sable does not know that the player hangs on a
 * wall: after a spinning structure he was pulled sideways endlessly, and letting go of a second structure he flew away. We zero this
 * field when the player has grabbed a surface. Found by a trap in the log (the author's idea): the field's value matched the pull.
 * If there is no such field, we write to the log and do nothing.
 */
final class InheritedSpeed {
    private InheritedSpeed() {}

    private static final String NAME = "sable$inheritedVelocity";
    private static Field field;
    private static boolean broken;

    static void drop(Player p) {
        if (broken) {
            return;
        }
        try {
            if (field == null) {
                Field f = LivingEntity.class.getDeclaredField(NAME);
                f.setAccessible(true);
                field = f;
            }
            if (field.get(p) instanceof Vector3d v) {
                v.zero();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
            GravityClimbCreate.LOGGER.warn("Gravity Climb: Sable has no {}, the player may be pulled along a wall after a spinning structure",
                    NAME, e);
        }
    }
}
