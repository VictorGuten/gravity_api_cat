package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobAim;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: то же для мобов с «мозгом» (пиглины, варден, хоглины): куда идти и куда смотреть - к глазам игрока на стене.
 * The same for mobs with a "brain" (piglins, the warden, hoglins): where to walk and look - to the eyes of a player on a
 * wall.
 */
@Mixin(EntityTracker.class)
public abstract class EntityTrackerMixin {
    @Shadow @Final private Entity entity;

    @Inject(method = "currentPosition", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$eyes(CallbackInfoReturnable<Vec3> cir) {
        if (MobAim.turned(this.entity)) {
            cir.setReturnValue(this.entity.getEyePosition());
        }
    }

    @Inject(method = "currentBlockPosition", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$eyeBlock(CallbackInfoReturnable<BlockPos> cir) {
        if (MobAim.turned(this.entity)) {
            cir.setReturnValue(MobAim.walkTarget(this.entity, this.entity.blockPosition()));
        }
    }
}
