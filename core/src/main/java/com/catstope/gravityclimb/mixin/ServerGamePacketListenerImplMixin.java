package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Серверные проверки движения для лазающего игрока.
 * Server movement checks for a climbing player.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

    @Shadow
    public ServerPlayer player;

    /**
     * Проверка «moved wrongly» (только вне креатива): сервер повторяет шаг по ванильным правилам,
     * а огибание рёбер и прилипание считает клиент - на рёбрах сервер откатывал игрока. Для прилипшего
     * игрока эту одну проверку пропускаем (как в креативе); проверки скорости остаются.
     * The "moved wrongly" check (only outside creative): the server repeats the step by vanilla rules, while rounding edges
     * and sticking are computed by the client - at edges the server rolled the player back. For an attached player this one
     * check is skipped (as in creative); the speed checks stay.
     */
    @ModifyExpressionValue(method = "handleMovePlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayerGameMode;isCreative()Z"))
    private boolean gravityApiCat$trustClimber(boolean creative) {
        if (creative) {
            return true;
        }
        ClimbState s = ClimbLogic.state(this.player);
        if (s.active() && (s.attached || !ClimbState.isIdentity(s.frame) || s.boxAxis != Direction.UP)) {
            return true;
        }
        if (!s.enabled) {
            return false;
        }
        // 26.12: рядом с кораблём (Sable) и в прыжке с его палубы: прыжок считает клиент (DeckJump), а сервер повторял бы его
        // ровной по миру коробкой и откатывал игрока
        // near a (Sable) ship and in a jump off its deck: the client computes the jump (DeckJump), while the server would repeat
        // it by a world-straight box and roll the player back
        boolean[] ship = {false};
        com.catstope.gravityclimb.climb.MovingSurfaces.find(this.player, this.player.getBoundingBox().inflate(2.0),
                c -> ship[0] |= c.collidesNatively());
        return ship[0];
    }

    /**
     * 20.12 (наклонная лента, шаг 2): проверка «новый хитбокс задел блоки, которых не касался старый» откатывает игрока.
     * На наклонной ленте Create наш игрок идёт по ровной плите, а его ровный по миру хитбокс углом задевает ступеньки
     * ленты - каждый шаг это «новые» блоки, и сервер дёргал бы игрока назад. Для прилипшего лазающего игрока рядом
     * с такой «виртуальной» поверхностью (MovingSurface.replacesWorldBlocks) эту проверку пропускаем.
     * require = 0: если в этой версии игры метод называется иначе, игра всё равно запустится (тогда будут откаты).
     *
     * The check "the new hitbox touched blocks the old one did not" rolls the player back. On a sloped Create belt our
     * player walks on a flat slab, and the corner of his world-straight hitbox catches the belt's steps - every step touches
     * "new" blocks, and the server would jerk the player back. For an attached climbing player near such a "virtual" surface
     * (MovingSurface.replacesWorldBlocks) this check is skipped. require = 0: if the method is named differently in this
     * game version, the game will still start (then there will be rollbacks).
     */
    @Inject(method = "isPlayerCollidingWithAnythingNew", at = @At("HEAD"), cancellable = true, require = 0)
    private void gravityApiCat$virtualSurface(net.minecraft.world.level.LevelReader level, net.minecraft.world.phys.AABB box,
                                              double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        ClimbState s = ClimbLogic.state(this.player);
        if (s.active() && s.enabled && s.attached
                && !com.catstope.gravityclimb.climb.MovingSurfaces.replacing(this.player, box.inflate(0.5)).isEmpty()) {
            cir.setReturnValue(false);
        }
    }

    /**
     * Игрок, висящий на стене/потолке, не «парит» - чтобы сервер не кикал за полёт.
     * A player hanging on a wall or ceiling does not "float" - so that the server does not kick him for flying.
     */
    @Inject(method = "noBlocksAround", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$notFloating(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (gravityClimb$sideVehicle(entity)) {
            cir.setReturnValue(false);
            return;
        }
        if (entity instanceof Player p) {
            ClimbState s = ClimbLogic.state(p);
            // своя гравитация: игрок, падающий вбок или вверх, не «парит» (по высоте мира он почти не опускается)
            // own gravity: a player falling sideways or up does not "float" (by the world's height he hardly goes down)
            if ((s.enabled && s.attached) || s.hasCustomGravity()) {
                cir.setReturnValue(false);
            }
        }
    }

    /**
     * Ваниль сбрасывает высоту падения, когда игрок сдвинулся вверх по Y мира. При своей гравитации «вверх»
     * другой (при гравитации вверх игрок падает как раз вверх по миру) - сброс делает ServerPlayerMixin по её оси.
     * Vanilla resets the fall height when the player moved up the world's Y. With own gravity "up" is different (with
     * gravity up the player falls exactly up the world) - ServerPlayerMixin does the reset along its axis.
     */
    @com.llamalad7.mixinextras.injector.v2.WrapWithCondition(method = "handleMovePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;resetFallDistance()V"))
    private boolean gravityApiCat$keepGravityFall(ServerPlayer self) {
        return !ClimbLogic.state(self).hasCustomGravity();
    }

    /**
     * Лодка или вагонетка, которая повёрнута или вот-вот повернётся (сервер узнаёт о входе в зону чуть позже клиента).
     * A boat or minecart that is turned or is about to turn (the server learns about entering a zone slightly later than the
     * client).
     */
    @org.spongepowered.asm.mixin.Unique
    private static boolean gravityClimb$sideVehicle(Entity e) {
        if (!com.catstope.gravityclimb.zone.VehicleGravity.turns(e)) {
            return false;
        }
        com.catstope.gravityclimb.zone.GravityField.Pull own = com.catstope.gravityclimb.zone.GravityField.own(e);
        return com.catstope.gravityclimb.zone.VehicleGravity.up(e) != null || own != null
                || com.catstope.gravityclimb.zone.GravityField.at(e.level(), e.getBoundingBox().getCenter()) != null;
    }

    /**
     * 25.12: сервер повторяет путь лодки по ванильным правилам и при расхождении возвращает её назад. Повёрнутую лодку
     * ведёт клиент (как и игрока на стене): ваниль отменяет откат, если лодка «уже была в блоке», - этим и пользуемся.
     * The server repeats the boat's path by vanilla rules and returns it back if there is a difference. A turned boat is led
     * by the client (like a player on a wall): vanilla cancels the rollback if the boat "was already in a block" - this is
     * what we use.
     */
    @ModifyExpressionValue(method = "handleMoveVehicle", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/server/level/ServerLevel;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean gravityClimb$trustBoat(boolean free) {
        Entity vehicle = this.player.getRootVehicle();
        return free && !gravityClimb$sideVehicle(vehicle);
    }
}
