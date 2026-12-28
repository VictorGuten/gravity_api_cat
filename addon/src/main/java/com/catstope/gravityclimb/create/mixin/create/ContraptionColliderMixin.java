package com.catstope.gravityclimb.create.mixin.create;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.create.contraption.AlignedOBB;
import com.catstope.gravityclimb.create.contraption.RotatedOBB;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ContraptionCollider;
import com.simibubi.create.foundation.collision.OrientedBB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Миксин в столкновения штук Create. Create возит стоящих на штуке сущностей сам: после столкновения
 * сдвигает их на перемещение точки касания (getContactPointMotion), считая, что они стоят на полу.
 * Ещё (0.6.0): прилипшему к штуке игроку Create сталкивает не мировой хитбокс, а повёрнутый (ровный относительно штуки).
 * Игрока на стене или потолке штуки возим мы (ClimbLogic.carryWithSurface), и двойной перенос
 * заставлял его сползать на быстро вращающихся штуках. Для такого игрока перенос Create отключаем;
 * выталкивание из блоков штуки остаётся как было.
 * Применяется, только если Create установлен (CompatMixinPlugin).
 */
@Mixin(ContraptionCollider.class)
public abstract class ContraptionColliderMixin {

    /**
     * Повёрнутый хитбокс (0.6.0): Create строит коробку игрока из его мирового осевого хитбокса и наклоняет её
     * вместе со штукой - на наклонённой палубе она стоит углом. Если игрок прилип к этой штуке, отдаём Create
     * нашу коробку, ровную относительно штуки (ClimbLogic.alignedBoxFor), с единичным поворотом (AlignedOBB).
     * Остальные сущности и игроки без лазания - как было.
     */
    @WrapOperation(method = "collideEntities",
            at = @At(value = "NEW",
                    target = "(Lnet/minecraft/world/phys/AABB;)Lcom/simibubi/create/foundation/collision/OrientedBB;"))
    private static OrientedBB gravityClimb$alignedBox(AABB localBB, Operation<OrientedBB> original,
                                                     @Local(argsOnly = true) AbstractContraptionEntity contraption,
                                                     @Local Entity entity) {
        if (entity instanceof Player p) {
            ClimbLogic.AlignedBox box = ClimbLogic.alignedBoxFor(p, contraption);
            if (box != null) {
                return AlignedOBB.of(box.local(), box.axis());
            }
            // 19.12: соседняя штука (стык двух штук) - та же наша коробка, переведённая в её координаты.
            // 20.12: при /climb сюда не доходим (соседей сталкивает наш шаг); нужно для своей гравитации без /climb
            ClimbLogic.AlignedBox onOther = ClimbLogic.alignedBoxOnOther(p, contraption);
            if (onOther != null) {
                RotatedOBB rotated = RotatedOBB.of(onOther, contraption);
                if (rotated != null) {
                    return rotated;
                }
            }
        }
        return original.call(localBB);
    }

    /**
     * Перенос точки касания: для игрока, которого возим мы (по этой же штуке), - ноль.
     * Игрока узнаём по позиции: Create передаёт сюда ровно entity.position().
     */
    @WrapOperation(method = "collideEntities",
            at = @At(value = "INVOKE",
                    target = "Lcom/simibubi/create/content/contraptions/AbstractContraptionEntity;getContactPointMotion(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private static Vec3 gravityApiCat$noDoubleCarry(AbstractContraptionEntity contraption, Vec3 point, Operation<Vec3> original) {
        Player carried = ClimbLogic.carriedPlayer;
        if (carried != null && ClimbLogic.carriedBy == contraption && carried.level() == contraption.level()
                && point.equals(carried.position())) {
            return Vec3.ZERO;
        }
        return original.call(contraption, point);
    }
}
