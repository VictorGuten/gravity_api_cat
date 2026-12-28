package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.MobPaths;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: путь по стене или потолку: точка для ног - на своей грани блока, а не на нижней.
 * A path along a wall or ceiling: the feet point is on the mob's own face of the block, not on the lower one.
 */
@Mixin(Path.class)
public abstract class PathMixin implements MobPaths.Turned {
    @Unique
    private Direction gravityClimb$up;

    @Override
    public void gravityClimb$setUp(Direction up) {
        this.gravityClimb$up = up;
    }

    @Inject(method = "getEntityPosAtNode", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$feet(Entity entity, int index, CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null) {
            cir.setReturnValue(MobPaths.feetAt(this.gravityClimb$up, ((Path) (Object) this).getNodePos(index), entity.getBbWidth()));
        }
    }
}
