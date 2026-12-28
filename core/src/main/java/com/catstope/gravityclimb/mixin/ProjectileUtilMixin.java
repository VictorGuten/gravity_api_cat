package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 21.12: попадания по игроку, прилипшему к штуке Create, - по повёрнутому («оранжевому») хитбоксу, а не по ровному.
 * Через эти два метода ваниль ищет, кого задел луч: первый - рука и крестовина, второй - стрелы и другие снаряды.
 * Игроков на штуках из ванильного поиска исключаем и проверяем сами (ClimbLogic.hitRealBoxes).
 * Hits on a player attached to a Create contraption go by the turned ("orange") hitbox, not by the straight one. Through
 * these two methods vanilla looks for whom the ray touched: the first is the hand and the crosshair, the second is arrows
 * and other projectiles. Players on contraptions are excluded from the vanilla search and checked by us
 * (ClimbLogic.hitRealBoxes).
 */
@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilMixin {
    @Unique
    private static final String HAND = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;"
            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)"
            + "Lnet/minecraft/world/phys/EntityHitResult;";
    @Unique
    private static final String SHOT = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;"
            + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
            + "Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;";

    @ModifyVariable(method = {HAND, SHOT}, at = @At("HEAD"), argsOnly = true)
    private static Predicate<Entity> gravityClimb$skipAligned(Predicate<Entity> filter) {
        return MovingSurfaces.any() && !(filter instanceof ClimbLogic.SkipAligned) ? new ClimbLogic.SkipAligned(filter) : filter;
    }

    @Inject(method = HAND, at = @At("RETURN"), cancellable = true)
    private static void gravityClimb$hand(Entity shooter, Vec3 from, Vec3 to, AABB area, Predicate<Entity> filter, double maxSqr,
                                          CallbackInfoReturnable<EntityHitResult> cir) {
        if (filter instanceof ClimbLogic.SkipAligned skip) {
            EntityHitResult old = cir.getReturnValue();
            EntityHitResult hit = ClimbLogic.hitRealBoxes(old, shooter.level(), shooter, from, to, skip, maxSqr, -1.0F);
            if (hit != old) {
                cir.setReturnValue(hit);
            }
        }
    }

    @Inject(method = SHOT, at = @At("RETURN"), cancellable = true)
    private static void gravityClimb$shot(Level level, Entity projectile, Vec3 from, Vec3 to, AABB area, Predicate<Entity> filter,
                                          float inflate, CallbackInfoReturnable<EntityHitResult> cir) {
        if (filter instanceof ClimbLogic.SkipAligned skip) {
            EntityHitResult old = cir.getReturnValue();
            EntityHitResult hit = ClimbLogic.hitRealBoxes(old, level, projectile, from, to, skip, Double.MAX_VALUE, Math.max(inflate, 0.0F));
            if (hit != old) {
                cir.setReturnValue(hit);
            }
        }
    }
}
