package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobPaths;
import com.catstope.gravityclimb.zone.VehicleGravity;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: ваниль опускает цель пути на пол мира - мобу на стене опускаем на его «пол».
 * Vanilla lowers the path target to the floor of the world - for a mob on a wall we lower it to its "floor".
 */
@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationMixin extends PathNavigation {

    protected GroundPathNavigationMixin(Mob mob, Level level) {
        super(mob, level);
    }

    @Inject(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$ownFloor(BlockPos target, int accuracy, CallbackInfoReturnable<Path> cir) {
        Direction up = VehicleGravity.up(this.mob);
        if (up != null) {
            cir.setReturnValue(this.createPath(Set.of(MobPaths.onFloor(this.level, up, target)), 8, false, accuracy));
        }
    }
}
