package com.catstope.gravityclimb.create.mixin.create;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.create.contraption.CreateSurfaces;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Миксин в сущность штуки Create. Пока игрок висит на стене или потолке штуки, его везём мы
 * (ClimbLogic.carryWithSurface) и сами не пускаем в её блоки (обрезка движения в EntityMixin).
 * Столкновения Create поверх этого только мешали: у быстро вращающейся штуки они передавали игроку
 * скорость её края, и игрока выбрасывало на несколько блоков. Поэтому с такой штукой Create его не сталкивает;
 * с остальными штуками и на полу всё как обычно. Применяется, только если Create установлен.
 */
@Mixin(AbstractContraptionEntity.class)
public abstract class AbstractContraptionEntityMixin {

    /**
     * canCollideWith(): игрока, которого везёт наш мод по этой штуке, Create не сталкивает.
     */
    @Inject(method = "canCollideWith", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$skipCarried(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity != null && entity == ClimbLogic.carriedPlayer && ClimbLogic.carriedBy == (Object) this) {
            cir.setReturnValue(false);
        } else if (entity instanceof net.minecraft.world.entity.player.Player p && ClimbLogic.stepHandlesContraptions(p)
                && CreateSurfaces.stepCanHandle((AbstractContraptionEntity) (Object) this)) {
            // 26.12: кроме штук, которые наш шаг не ведёт (на корабле с изменённым масштабом) - они остаются за Create
            // except contraptions our step does not handle (on a scaled ship) - those are left to Create
            // 19.12 (3): со соседними штуками игрока, которого возим по штуке, сталкивает наш шаг (повёрнутой коробкой)
            cir.setReturnValue(false);
        }
    }
}
