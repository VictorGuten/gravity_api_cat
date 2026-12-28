package com.catstope.gravityclimb.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к закрытому полю LivingEntity.jumping (зажат ли прыжок) - нужен плаванию при своей гравитации.
 * Access to the private field LivingEntity.jumping (whether jump is held) - needed for swimming with own gravity.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("jumping")
    boolean gravityApiCat$isJumping();
}
