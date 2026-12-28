package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Снежки, яйца, жемчуг, зелья лазающего игрока появляются у его глаз.
 * Snowballs, eggs, pearls and potions of a climbing player appear at his eyes.
 */
@Mixin(ThrowableProjectile.class)
public abstract class ThrowableProjectileMixin {

    /**
     * После конструктора броскового снаряда с владельцем - перенести его к глазам лазающего владельца.
     * After the constructor of a thrown projectile with an owner - move it to the eyes of the climbing owner.
     */
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;)V",
            at = @At("RETURN"))
    private void gravityApiCat$spawnAtEyes(EntityType<? extends ThrowableProjectile> type, LivingEntity owner, Level level,
                                          CallbackInfo ci) {
        ClimbLogic.placeAtEyes((ThrowableProjectile) (Object) this, owner);
    }
}
