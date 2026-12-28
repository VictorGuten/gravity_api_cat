package com.catstope.gravityclimb.mixin.client;

import com.catstope.gravityclimb.client.ClimbPick;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Миксин в выбор блока под крестовиной. Пока игрок висит на стене или потолке, блок под крестовиной
 * ищет наш мод (ClimbPick): другие моды (Sable) ищут блоки своих кораблей своим способом и на стене промахиваются.
 * Mixin into choosing the block under the crosshair. While the player hangs on a wall or ceiling, our mod (ClimbPick) looks
 * for the block under the crosshair: other mods (Sable) look for blocks of their ships in their own way and miss on a wall.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final Minecraft minecraft;

    /**
     * pick(): после обычного поиска - наш, если игрок висит на стене/потолке.
     * pick(): after the usual search - ours, if the player hangs on a wall or ceiling.
     */
    @Inject(method = "pick(F)V", at = @At("TAIL"))
    private void gravityApiCat$climbPick(float partialTicks, CallbackInfo ci) {
        ClimbPick.repick(this.minecraft, partialTicks);
    }
}
