package com.catstope.gravityclimb.create.contraption;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.MovingSurface;
import com.catstope.gravityclimb.create.mixin.create.Matrix3dAccessor;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.foundation.collision.Matrix3d;
import com.simibubi.create.foundation.collision.OrientedBB;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Повёрнутая коробка Create для СОСЕДНЕЙ штуки (19.12, стык двух штук).
 * Игрок прилип к штуке А, и с её блоками сталкивается коробкой, ровной относительно А (повёрнутый хитбокс).
 * Со второй штукой Б Create сталкивал его обычным мировым хитбоксом, наклонённым под угол Б: на внешнем углу стыка
 * такая коробка стояла «углом» к Б и подкидывала игрока, на внутреннем - проходила в блоки Б.
 * Теперь Create получает ту же нашу коробку (ровную относительно А), переведённую в координаты Б: в них она
 * повёрнута ровно на разницу поворотов двух штук.
 * Поворот у Create (проверено на его классах 19.12): матрица переводит оси коробки в координаты штуки - её столбцы
 * это оси коробки, записанные в координатах штуки. Для обычной сущности оси коробки - оси мира.
 * Create потом ещё раз зовёт setRotation(матрица Б) - её не принимаем, наш поворот уже учитывает Б.
 * 20.12: при /climb соседние штуки сталкивает наш шаг по штуке (stepHandlesContraptions), и Create этот класс
 * не зовёт. Работает для своей гравитации без /climb (стоишь на штуке с повёрнутым «низом» и подходишь к соседней).
 * Не удалять.
 * Класс грузится только с установленным Create.
 */
public final class RotatedOBB extends OrientedBB {
    /** Поворот задан конструктором; дальнейшие setRotation от Create не применяются. */
    private final boolean locked;

    private RotatedOBB(Vec3 center, Vec3 extents, Matrix3d rotation) {
        super(center, extents, rotation);
        this.locked = true;
    }

    /**
     * Коробка игрока box (ровная относительно своей штуки box.surface) в координатах соседней штуки other.
     * null - не удалось посчитать (сбой позы).
     */
    public static RotatedOBB of(ClimbLogic.AlignedBox box, AbstractContraptionEntity other) {
        MovingSurface a = box.surface();
        AABB b = AlignedOBB.trimmed(box.local(), box.axis());
        Vec3 center = other.toLocalVector(a.toWorld(b.getCenter()), 1.0F);
        // оси штуки А -> в мир -> в координаты Б (только поворот)
        Vec3 cx = other.reverseRotation(a.dirToWorld(new Vec3(1.0, 0.0, 0.0)), 1.0F);
        Vec3 cy = other.reverseRotation(a.dirToWorld(new Vec3(0.0, 1.0, 0.0)), 1.0F);
        Vec3 cz = other.reverseRotation(a.dirToWorld(new Vec3(0.0, 0.0, 1.0)), 1.0F);
        if (!finite(center) || !finite(cx) || !finite(cy) || !finite(cz)
                || cx.lengthSqr() < 1.0E-6 || cy.lengthSqr() < 1.0E-6 || cz.lengthSqr() < 1.0E-6) {
            return null;
        }
        cx = cx.normalize();
        cy = cy.normalize();
        cz = cz.normalize();
        Matrix3d m = new Matrix3d();
        Matrix3dAccessor acc = (Matrix3dAccessor) m;
        acc.gravityClimb$setM00(cx.x);
        acc.gravityClimb$setM10(cx.y);
        acc.gravityClimb$setM20(cx.z);
        acc.gravityClimb$setM01(cy.x);
        acc.gravityClimb$setM11(cy.y);
        acc.gravityClimb$setM21(cy.z);
        acc.gravityClimb$setM02(cz.x);
        acc.gravityClimb$setM12(cz.y);
        acc.gravityClimb$setM22(cz.z);
        return new RotatedOBB(center, new Vec3(b.getXsize() * 0.5, b.getYsize() * 0.5, b.getZsize() * 0.5), m);
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }

    /**
     * Поворот от Create не принимаем: наш уже переводит коробку в координаты этой штуки.
     */
    @Override
    public void setRotation(Matrix3d rotation) {
        if (!locked) {
            super.setRotation(rotation);
        }
    }
}
