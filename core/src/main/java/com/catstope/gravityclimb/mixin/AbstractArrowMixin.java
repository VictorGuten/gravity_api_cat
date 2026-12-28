package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Стрелы и трезубцы лазающего игрока появляются у его глаз (арбалет не вызывает shootFromRotation).
 * Arrows and tridents of a climbing player appear at his eyes (a crossbow does not call shootFromRotation).
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowMixin {

    /**
     * После конструктора стрелы с владельцем - перенести её к глазам лазающего владельца.
     * After the constructor of an arrow with an owner - move it to the eyes of the climbing owner.
     */
    @Inject(method = "<init>(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("RETURN"))
    private void gravityApiCat$spawnAtEyes(EntityType<? extends AbstractArrow> type, LivingEntity owner, Level level,
                                          ItemStack pickup, ItemStack weapon, CallbackInfo ci) {
        ClimbLogic.placeAtEyes((AbstractArrow) (Object) this, owner);
    }
}
