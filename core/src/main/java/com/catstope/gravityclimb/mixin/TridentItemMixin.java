package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.OwnDown;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Трезубец с Тягуном: рывок туда, куда игрок смотрит на самом деле, и отрыв от своего «пола» (OwnDown).
 * Riptide trident: a dash where the player really looks and a lift-off from his own "floor" (OwnDown).
 */
@Mixin(TridentItem.class)
public abstract class TridentItemMixin {

    /**
     * Толчок рывка - по настоящему взгляду.
     * The push of the dash - along the real look.
     */
    @WrapOperation(method = "releaseUsing", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;push(DDD)V"))
    private void gravityClimb$riptide(Player player, double x, double y, double z, Operation<Void> original) {
        Vec3 v = OwnDown.riptide(player, new Vec3(x, y, z));
        original.call(player, v.x, v.y, v.z);
    }

    /**
     * Подброс с земли - от своего «пола».
     * The toss from the ground - from his own "floor".
     */
    @WrapOperation(method = "releaseUsing", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
    private void gravityClimb$lift(Player player, MoverType type, Vec3 motion, Operation<Void> original) {
        original.call(player, type, OwnDown.riptideLift(player, motion));
    }
}
