package com.catstope.gravityclimb.create.mixin.create;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.transport.BeltMovementHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 20.12: перевозка лентой Create. Create считает, что сущность стоит на ленте сверху: тянет её к середине ленты
 * и сбрасывает с края. Игрока с /climb лента везёт по любой грани сама (BeltSurfaceMotion через ядро),
 * поэтому для него перевозку Create выключаем. Остальные сущности и игроки без /climb - как было.
 * Применяется, только если Create установлен (CompatMixinPlugin).
 */
@Mixin(BeltMovementHandler.class)
public abstract class BeltMovementHandlerMixin {

    @Inject(method = "transportEntity", at = @At("HEAD"), cancellable = true)
    private static void gravityClimb$skipClimber(BeltBlockEntity belt, Entity entity,
                                                 BeltMovementHandler.TransportedEntityInfo info, CallbackInfo ci) {
        if (entity instanceof Player p && ClimbLogic.state(p).enabled) {
            ci.cancel();
        }
    }
}
