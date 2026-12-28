package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import java.util.Arrays;
import java.util.Comparator;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * «Куда смотрит игрок» для установки блоков (бочки, наблюдатели, раздатчики, поршни):
 * ваниль считает по yaw/pitch (у нас локальные), берём настоящий вектор взгляда.
 * "Where the player looks" for placing blocks (barrels, observers, dispensers, pistons): vanilla computes it from yaw/pitch
 * (ours are local), we take the real look vector.
 */
@Mixin(Direction.class)
public abstract class DirectionMixin {

    /**
     * Отсортировать 6 направлений по близости к настоящему взгляду (форма как у ванили: a, b, c, -c, -b, -a).
     * Sort the 6 directions by closeness to the real look (the same shape as in vanilla: a, b, c, -c, -b, -a).
     */
    @Inject(method = "orderedByNearest", at = @At("HEAD"), cancellable = true)
    private static void gravityApiCat$orderedByNearest(Entity entity, CallbackInfoReturnable<Direction[]> cir) {
        if (!(entity instanceof Player p) || ClimbState.isIdentity(ClimbLogic.state(p).frame)) {
            return;
        }
        Vec3 look = p.getViewVector(1.0F); // EntityMixin уже повернул его в мир / already rotated into the world by EntityMixin
        Direction[] dirs = Direction.values().clone();
        // сначала ближайшие; порядок как у ванили: a, b, c, -c, -b, -a
        // nearest first; the result has the same shape as vanilla: a, b, c, -c, -b, -a
        Arrays.sort(dirs, Comparator.comparingDouble(
                (Direction d) -> -(d.getStepX() * look.x + d.getStepY() * look.y + d.getStepZ() * look.z)));
        cir.setReturnValue(dirs);
    }
}
