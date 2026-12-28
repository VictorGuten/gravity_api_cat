package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.zone.VehicleGravity;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: плевок ламы на стене - от настоящей морды, а не от точки ног.
 * The spit of a llama on a wall starts at the real muzzle, not at the feet point.
 */
@Mixin(LlamaSpit.class)
public abstract class LlamaSpitMixin {

    @Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/animal/horse/Llama;)V", at = @At("RETURN"))
    private void gravityClimb$fromMouth(Level level, Llama llama, CallbackInfo ci) {
        Direction up = VehicleGravity.up(llama);
        if (up != null) {
            LlamaSpit self = (LlamaSpit) (Object) this;
            ClimbLogic.placeAtEyes(self, llama);
            double k = (llama.getBbWidth() + 1.0) * 0.5;
            float yaw = llama.yBodyRot * Mth.DEG_TO_RAD;
            self.setPos(self.position().add(VehicleGravity.turn(up, new Vec3(-Mth.sin(yaw) * k, 0.0, Mth.cos(yaw) * k))));
            self.setOldPosAndRot();
        }
    }
}
