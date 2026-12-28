package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobPaths;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: мобы на стене и потолке: поиск пути в повёрнутой картинке (MobPaths) и движение по найденным точкам.
 * Mobs on walls and ceilings: pathfinding in the turned picture (MobPaths) and moving along the points found.
 */
@Mixin(PathNavigation.class)
public abstract class PathNavigationMixin {
    @Shadow @Final protected Mob mob;
    @Shadow @Final protected Level level;
    @Shadow protected Path path;
    @Shadow protected float maxDistanceToWaypoint;

    @Shadow
    protected abstract Vec3 getTempMobPos();

    @Shadow
    protected abstract void doStuckDetection(Vec3 pos);

    @WrapOperation(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/pathfinder/PathFinder;findPath(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;Ljava/util/Set;FIF)Lnet/minecraft/world/level/pathfinder/Path;"))
    private Path gravityClimb$turnedSearch(PathFinder finder, PathNavigationRegion region, Mob self, Set<BlockPos> targets, float range,
                                           int accuracy, float visited, Operation<Path> original) {
        Direction up = VehicleGravity.up(self);
        return up == null ? original.call(finder, region, self, targets, range, accuracy, visited)
                : MobPaths.find(self, up, region, targets, (r, t) -> original.call(finder, r, self, t, range, accuracy, visited));
    }

    /**
     * Дошёл ли до очередной точки - вдоль своего «пола».
     * Whether the next point is reached - along its own "floor".
     */
    @Inject(method = "followThePath", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$follow(CallbackInfo ci) {
        Direction up = VehicleGravity.up(this.mob);
        if (up == null) {
            return;
        }
        float w = this.mob.getBbWidth();
        this.maxDistanceToWaypoint = w > 0.75F ? w / 2.0F : 0.75F - w / 2.0F;
        Vec3 d = VehicleGravity.unturn(up, this.path.getNextEntityPos(this.mob).subtract(this.mob.position()));
        if (Math.abs(d.x) <= this.maxDistanceToWaypoint && Math.abs(d.z) <= this.maxDistanceToWaypoint && Math.abs(d.y) < 1.0) {
            this.path.advance();
        }
        this.doStuckDetection(this.getTempMobPos());
        ci.cancel();
    }

    @Inject(method = "getGroundY", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$pointAsIs(Vec3 point, CallbackInfoReturnable<Double> cir) {
        if (VehicleGravity.up(this.mob) != null) {
            cir.setReturnValue(point.y);
        }
    }

    @Inject(method = "isStableDestination", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$stable(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Direction up = VehicleGravity.up(this.mob);
        if (up != null) {
            cir.setReturnValue(MobPaths.hasFloor(this.level, up, pos));
        }
    }
}
