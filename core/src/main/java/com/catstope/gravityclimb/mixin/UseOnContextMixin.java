package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Установка блоков со стены: таблички/флаги берут угол поворота, кровати/сундуки/ступеньки/печки -
 * горизонтальное направление. Ваниль берёт их из локального yaw; берём из настоящего взгляда.
 * Placing blocks from a wall: signs and banners take the rotation angle, beds, chests, stairs and furnaces - the horizontal
 * direction. Vanilla takes them from the local yaw; we take them from the real look.
 */
@Mixin(UseOnContext.class)
public abstract class UseOnContextMixin {
    @Shadow @Final @Nullable private Player player;

    /**
     * getRotation(): угол для табличек и флагов.
     * getRotation(): the angle for signs and banners.
     */
    @Inject(method = "getRotation", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$rotation(CallbackInfoReturnable<Float> cir) {
        if (this.player != null) {
            Float yaw = ClimbLogic.placementYaw(this.player);
            if (yaw != null) {
                cir.setReturnValue(yaw);
            }
        }
    }

    /**
     * getHorizontalDirection(): сторона света для кроватей, сундуков, ступенек, печек.
     * getHorizontalDirection(): the compass direction for beds, chests, stairs, furnaces.
     */
    @Inject(method = "getHorizontalDirection", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$horizontal(CallbackInfoReturnable<Direction> cir) {
        if (this.player != null) {
            Float yaw = ClimbLogic.placementYaw(this.player);
            if (yaw != null) {
                cir.setReturnValue(Direction.fromYRot(yaw));
            }
        }
    }
}
