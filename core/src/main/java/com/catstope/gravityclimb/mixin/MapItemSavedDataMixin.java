package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 31.12: стрелка игрока на карте - по настоящему взгляду, а не по повороту вокруг его собственного «верха».
 * The player's arrow on a map follows the real look, not the turn around his own "up".
 */
@Mixin(MapItemSavedData.class)
public abstract class MapItemSavedDataMixin {

    @WrapOperation(method = "tickCarriedBy", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getYRot()F"))
    private float gravityClimb$realYaw(Player player, Operation<Float> original) {
        Float yaw = ClimbLogic.placementYaw(player);
        return yaw != null ? yaw : original.call(player);
    }
}
