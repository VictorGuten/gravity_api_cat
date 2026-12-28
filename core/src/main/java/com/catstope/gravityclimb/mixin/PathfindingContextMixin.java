package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.TurnedRegion;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.pathfinder.PathTypeCache;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: общий кэш типов блоков хранит координаты мира - в повёрнутой картинке он дал бы чужие блоки и испортился бы сам.
 * The shared cache of block types stores world coordinates - in the turned picture it would give wrong blocks and get
 * spoiled itself.
 */
@Mixin(PathfindingContext.class)
public abstract class PathfindingContextMixin {
    @Shadow @Final @Mutable
    private PathTypeCache cache;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gravityClimb$noCache(CollisionGetter level, Mob mob, CallbackInfo ci) {
        if (level instanceof TurnedRegion) {
            this.cache = null;
        }
    }
}
