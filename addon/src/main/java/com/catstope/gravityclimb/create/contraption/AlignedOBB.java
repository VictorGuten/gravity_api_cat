package com.catstope.gravityclimb.create.contraption;

import com.simibubi.create.foundation.collision.Matrix3d;
import com.simibubi.create.foundation.collision.OrientedBB;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Повёрнутая коробка Create (OrientedBB) для игрока с повёрнутым хитбоксом (0.6.0).
 * Create сталкивает сущность со штукой так: переводит её мировой хитбокс в координаты штуки (где блоки
 * стоят ровно) и поворачивает его матрицей штуки - получается наклонённая коробка, которая на наклонённой
 * палубе стоит углом. Нашему игроку вместо этого даём коробку, которая уже ровная в координатах штуки:
 * центр и размеры - из ClimbLogic.alignedBoxFor, поворот - единичный. Create потом ещё раз зовёт
 * setRotation(матрица штуки) - эту попытку пропускаем, поворот остаётся единичным.
 * Класс грузится только с установленным Create.
 */
public final class AlignedOBB extends OrientedBB {
    /** Поворот задан конструктором; дальнейшие setRotation от Create не применяются. */
    private final boolean locked;

    private AlignedOBB(Vec3 center, Vec3 extents) {
        super(center, extents, new Matrix3d().asIdentity());
        this.locked = true; // поля ставятся после конструктора OrientedBB, поэтому его собственный setRotation прошёл
    }

    /**
     * Коробка Create из нашей локальной коробки box с осью axis (в координатах штуки).
     * Как и Create для своего игрока: чуть раздуть (1e-7) и у высокого хитбокса срезать 0.125 со стороны головы
     * (у Create - сверху по миру, у нас - вдоль оси хитбокса), чтобы проходить под низкими потолками штуки.
     */
    public static AlignedOBB of(AABB box, Direction axis) {
        AABB b = trimmed(box, axis);
        return new AlignedOBB(b.getCenter(), new Vec3(b.getXsize() * 0.5, b.getYsize() * 0.5, b.getZsize() * 0.5));
    }

    /**
     * Наша коробка так, как её отдаём Create: срез 0.125 со стороны головы у высокого хитбокса и раздувание на 1e-7
     * (см. of). Общая часть с RotatedOBB (19.12).
     */
    static AABB trimmed(AABB box, Direction axis) {
        AABB b = box;
        double height = Math.abs(axis.getStepX()) * b.getXsize() + Math.abs(axis.getStepY()) * b.getYsize()
                + Math.abs(axis.getStepZ()) * b.getZsize();
        if (height > 1.0) {
            double cut = 0.125;
            b = switch (axis) {
                case UP -> b.setMaxY(b.maxY - cut);
                case DOWN -> b.setMinY(b.minY + cut);
                case EAST -> b.setMaxX(b.maxX - cut);
                case WEST -> b.setMinX(b.minX + cut);
                case SOUTH -> b.setMaxZ(b.maxZ - cut);
                case NORTH -> b.setMinZ(b.minZ + cut);
            };
        }
        return b.inflate(1.0E-7);
    }

    /**
     * Поворот от Create не принимаем: наша коробка уже ровная в координатах штуки.
     */
    @Override
    public void setRotation(Matrix3d rotation) {
        if (!locked) {
            super.setRotation(rotation);
        }
    }
}
