package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 31.12: толчок взрыва приходит клиенту отдельным пакетом. Ветер (TRIGGER_BLOCK: заряд ветра, вихрь, булава с порывом) отрывает
 * от стены и потолка (ClimbLogic.blowOff). Динамит и криперы не отрывают: урон со стены не сбрасывает (решение автора 20.12).
 * The push of an explosion comes to the client in its own packet. Wind (TRIGGER_BLOCK: a wind charge, a breeze, a Wind Burst
 * mace) tears the player off walls and ceilings (ClimbLogic.blowOff). TNT and creepers do not: damage does not throw him off a
 * wall (the author's decision).
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void gravityClimb$wind(ClientboundExplodePacket packet, CallbackInfo ci) {
        if (packet.getBlockInteraction() == Explosion.BlockInteraction.TRIGGER_BLOCK && Minecraft.getInstance().player != null) {
            ClimbLogic.blowOff(Minecraft.getInstance().player,
                    new Vec3(packet.getKnockbackX(), packet.getKnockbackY(), packet.getKnockbackZ()));
        }
    }
}
