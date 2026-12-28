package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 21.12: сервер проверяет, дотягивается ли игрок до цели, по её хитбоксу. Для цели на штуке Create - по повёрнутому
 * (коробка по миру, описанная вокруг него): иначе честный удар по телу, торчащему из ровного хитбокса, отменялся бы.
 * The server checks whether a player reaches a target by its hitbox. For a target on a Create contraption - by the turned
 * one (the world box around it): otherwise an honest hit on a body sticking out of the straight hitbox would be cancelled.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class InteractReachMixin {
    @Shadow
    public ServerPlayer player;

    @ModifyVariable(method = "handleInteract", at = @At("STORE"), ordinal = 0)
    private AABB gravityClimb$realReach(AABB box, ServerboundInteractPacket packet) {
        ClimbLogic.AlignedBox real = ClimbLogic.realBox(packet.getTarget(this.player.serverLevel()));
        return real == null ? box : MovingSurfaces.worldBounds(real.surface(), real.local());
    }
}
