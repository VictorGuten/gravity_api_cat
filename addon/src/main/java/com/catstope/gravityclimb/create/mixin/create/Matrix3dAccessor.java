package com.catstope.gravityclimb.create.mixin.create;

import com.simibubi.create.foundation.collision.Matrix3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к ячейкам матрицы поворота Create (19.12): у Matrix3d нет способа задать произвольный поворот,
 * а нам нужен поворот «штука А -> штука Б» для коробки игрока на стыке двух штук (RotatedOBB).
 * Применяется, только если Create установлен (CompatMixinPlugin).
 */
@Mixin(Matrix3d.class)
public interface Matrix3dAccessor {
    @Accessor("m00") void gravityClimb$setM00(double v);
    @Accessor("m01") void gravityClimb$setM01(double v);
    @Accessor("m02") void gravityClimb$setM02(double v);
    @Accessor("m10") void gravityClimb$setM10(double v);
    @Accessor("m11") void gravityClimb$setM11(double v);
    @Accessor("m12") void gravityClimb$setM12(double v);
    @Accessor("m20") void gravityClimb$setM20(double v);
    @Accessor("m21") void gravityClimb$setM21(double v);
    @Accessor("m22") void gravityClimb$setM22(double v);
}
