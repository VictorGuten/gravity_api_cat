package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobAim;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.navigation.WallClimberNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 25.12: мобы теряли игрока на стене: его точка ног лежит на грани и попадает в блок стены, а от сплошного блока ваниль ищет
 * место ВЫШЕ - зомби шёл искать дорогу на крышу. Ведём моба к уровню глаз игрока (MobAim.walkTarget).
 * Mobs lost a player on a wall: his feet point lies on the face and gets into the wall's block, and from a solid block
 * vanilla looks for a place HIGHER - a zombie went looking for a way to the roof. We lead the mob to the level of the
 * player's eyes (MobAim.walkTarget).
 */
@Mixin({PathNavigation.class, GroundPathNavigation.class, FlyingPathNavigation.class, WallClimberNavigation.class})
public abstract class MobPathMixin {

    @WrapOperation(method = "createPath(Lnet/minecraft/world/entity/Entity;I)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;blockPosition()Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$walkTarget(Entity target, Operation<BlockPos> original) {
        return MobAim.walkTarget(target, original.call(target));
    }
}
