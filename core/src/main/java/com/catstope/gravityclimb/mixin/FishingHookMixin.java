package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Миксин в FishingHook (поплавок удочки): лазающий игрок закидывает удочку туда, куда реально смотрит,
 * и поплавок вылетает от его настоящих глаз.
 *
 * Зачем: удочка не пользуется общим shootFromRotation (его уже чинит ProjectileMixin).
 * Конструктор поплавка сам считает скорость из углов игрока yRot/xRot, а у нас они локальные
 * (внутри рамки) - поэтому на стене и потолке поплавок улетал вбок. Ещё ваниль ставит поплавок
 * по X/Z ног, а на стене ноги - это точка на поверхности, а не под глазами.
 *
 * Mixin into FishingHook (the bobber): a climbing player casts the rod where he really looks, and the bobber flies out of
 * his real eyes.
 *
 * Why: the rod does not use the common shootFromRotation (ProjectileMixin already corrects that). The bobber's constructor
 * computes the speed itself from the player's angles yRot/xRot, and ours are local (inside the frame) - so on walls and
 * ceilings the bobber flew sideways. Vanilla also places the bobber by the X/Z of the feet, and on a wall the feet are a
 * point on the surface, not under the eyes.
 */
@Mixin(FishingHook.class)
public abstract class FishingHookMixin {

    /**
     * После ванильного конструктора поплавка с игроком: повернуть скорость рамкой и перенести поплавок к глазам.
     * Ванильная скорость посчитана из локальных углов, значит это вектор в локальной рамке - его достаточно
     * повернуть в мир (вместе со случайным разбросом, который ваниль уже добавила).
     * Работает на сервере (там создаётся поплавок); клиент получает позицию и скорость в пакете появления.
     * After the vanilla constructor of a bobber with a player: turn the speed by the frame and move the bobber to the eyes.
     * The vanilla speed is computed from local angles, so it is a vector in the local frame - it is enough to turn it to the
     * world (together with the random spread already added by vanilla). Works on the server (the bobber is created there);
     * the client gets the position and the speed in the spawn packet.
     */
    @Inject(method = "<init>(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/level/Level;II)V",
            at = @At("RETURN"))
    private void gravityApiCat$castAlongFrame(Player player, Level level, int luck, int lureSpeed, CallbackInfo ci) {
        FishingHook self = (FishingHook) (Object) this;
        Vec3 local = self.getDeltaMovement();
        Vec3 dir = ClimbLogic.localToWorld(player, local.x, local.y, local.z);
        if (dir == null) {
            return; // рамка ровная - всё как в ванилле / the frame is straight - everything as in vanilla
        }
        // ваниль сдвигает поплавок на 0.3 вперёд по горизонтали взгляда; у нас «горизонталь» - плоскость поверхности
        // vanilla shifts the bobber 0.3 forward along the horizontal of the look; our "horizontal" is the plane of the
        // surface
        float yaw = player.getYRot() * Mth.DEG_TO_RAD;
        Vec3 forward = ClimbLogic.localToWorld(player, -Mth.sin(yaw), 0.0, Mth.cos(yaw));
        Vec3 eye = player.getEyePosition();
        double x = eye.x + forward.x * 0.3;
        double y = eye.y + forward.y * 0.3;
        double z = eye.z + forward.z * 0.3;
        // поворот самого поплавка - по мировой скорости, как в ванилле
        // the turn of the bobber itself - by the world speed, as in vanilla
        float hookYaw = (float) (Mth.atan2(dir.x, dir.z) * Mth.RAD_TO_DEG);
        float hookPitch = (float) (Mth.atan2(dir.y, dir.horizontalDistance()) * Mth.RAD_TO_DEG);
        // moveTo обновляет и «прошлую» позицию/поворот - без рывка
        // moveTo also updates the "previous" position and turn - no jerk
        self.moveTo(x, y, z, hookYaw, hookPitch);
        self.setDeltaMovement(dir);
    }

    /**
     * 25.12: поплавок падает в сторону гравитации зоны (ваниль: каждый тик 0.03 вниз).
     * The bobber falls in the direction of the zone's gravity (vanilla: 0.03 down every tick).
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$zoneGravity(Vec3 v, double x, double y, double z,
                                          com.llamalad7.mixinextras.injector.wrapoperation.Operation<Vec3> original) {
        com.catstope.gravityclimb.zone.GravityField.Pull zone = y == -0.03
                ? com.catstope.gravityclimb.zone.GravityField.of((FishingHook) (Object) this) : null;
        return zone == null ? original.call(v, x, y, z)
                : v.add(com.catstope.gravityclimb.zone.GravityField.vec(zone.direction()).scale(0.03 * zone.strength()));
    }
}
