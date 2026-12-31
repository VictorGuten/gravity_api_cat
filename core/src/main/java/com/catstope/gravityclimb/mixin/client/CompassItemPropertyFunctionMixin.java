package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 31.12: компас, компас возрождения и компас с магнетитом на стене и потолке. Ваниль берёт направление на цель по X/Z мира, а
 * поворот игрока - вокруг его собственного «верха», и стрелка показывала так, будто он стоит на полу. Переводим направление
 * на цель в рамку игрока: стрелка показывает вдоль поверхности, на которой он стоит.
 * The compass, recovery compass and lodestone compass on walls and ceilings. Vanilla takes the direction to the target along the
 * world's X/Z, but the player's turn is around his own "up", and the needle pointed as if he stood on the floor. We bring the
 * direction to the target into the player's frame: the needle points along the surface he stands on.
 */
@Mixin(CompassItemPropertyFunction.class)
public abstract class CompassItemPropertyFunctionMixin {

    @Inject(method = "getAngleFromEntityToPos", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$ownPlane(Entity entity, BlockPos target, CallbackInfoReturnable<Double> cir) {
        if (entity instanceof Player p) {
            Vec3 v = ClimbLogic.worldToLocal(p, Vec3.atCenterOf(target).subtract(ClimbLogic.anchor(p)));
            if (v != null) {
                cir.setReturnValue(Math.atan2(v.z, v.x) / (Math.PI * 2.0));
            }
        }
    }
}
