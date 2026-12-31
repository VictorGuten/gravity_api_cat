package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.CommonHooks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Миксин в LivingEntity: движение, прыжок, шаг, лестницы, анимация и поворот тела лазающего игрока.
 * Mixin into LivingEntity: movement, jump, step, ladders, animation and body turning of a climbing player.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    @Shadow
    protected abstract float getJumpPower();

    @Shadow
    private Optional<BlockPos> lastClimbablePos;

    /**
     * 22.12: randomTeleport() (плод хоруса): стоящего на стене/потолке переносит на такую же грань, а не на пол мира.
     * randomTeleport() (chorus fruit): a player standing on a wall or ceiling is moved to the same kind of face, not to the
     * floor of the world.
     */
    @Inject(method = "randomTeleport", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$chorus(double x, double y, double z, boolean particles, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof net.minecraft.server.level.ServerPlayer p) {
            net.minecraft.core.Direction up = com.catstope.gravityclimb.climb.OwnDown.up(p);
            if (up != null && ClimbLogic.state(p).boxAxis == up) {
                cir.setReturnValue(com.catstope.gravityclimb.climb.OwnDown.teleportToOwnFloor(p, up, x, y, z));
            }
        }
    }

    /**
     * onClimbable(): лестницы/лианы проверяются у кубика ног, когда хитбокс повёрнут.
     * onClimbable(): ladders and vines are checked at the foot cube when the hitbox is turned.
     */
    @Inject(method = "onClimbable", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$climbable(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player p && !p.isSpectator()) {
            BlockPos pos = ClimbLogic.climbCheckPos(p);
            if (pos != null) {
                Optional<BlockPos> ladder = CommonHooks.isLivingOnLadder(p.level().getBlockState(pos), p.level(), pos, p);
                if (ladder.isPresent()) {
                    this.lastClimbablePos = ladder;
                }
                cir.setReturnValue(ladder.isPresent());
            }
        }
    }

    /**
     * travel(): движение по стенам/потолку (ClimbLogic.tryTravel).
     * travel(): movement on walls and ceilings (ClimbLogic.tryTravel).
     */
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$travel(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof Player p && ClimbLogic.tryTravel(p, input)) {
            ci.cancel();
        }
    }

    /**
     * 31.12: travel(): клавиши в воздухе, пока игрок не выпрямился после стены (ClimbLogic.airInput).
     * travel(): the keys in the air until the player has straightened up after a wall (ClimbLogic.airInput).
     */
    @ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true)
    private Vec3 gravityApiCat$airInput(Vec3 input) {
        return (Object) this instanceof Player p ? ClimbLogic.airInput(p, input) : input;
    }

    /**
     * jumpFromGround(): прыжок от поверхности вдоль нормали.
     * jumpFromGround(): a jump off the surface along the normal.
     */
    @Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$jump(CallbackInfo ci) {
        if ((Object) this instanceof Player p && ClimbLogic.tryJump(p, this.getJumpPower())) {
            ci.cancel();
        }
    }

    /**
     * maxUpStep(): ванильный шаг только на полу.
     * maxUpStep(): the vanilla step only on the floor.
     */
    @Inject(method = "maxUpStep", at = @At("RETURN"), cancellable = true)
    private void gravityApiCat$step(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.blocksStepUp(p)) {
            cir.setReturnValue(0.0F);
        }
    }

    /**
     * calculateEntityAnimation(): учитывать и вертикальное движение - иначе подъём по стене
     * выглядел застывшим для других игроков.
     * calculateEntityAnimation(): count vertical movement as well - otherwise climbing a wall looked frozen to other
     * players.
     */
    @ModifyVariable(method = "calculateEntityAnimation", at = @At("HEAD"), argsOnly = true)
    private boolean gravityApiCat$walkAnimUsesY(boolean includeHeight) {
        if (!includeHeight && (Object) this instanceof Player p && !com.catstope.gravityclimb.climb.ClimbState.isIdentity(ClimbLogic.state(p).frame)) {
            return true;
        }
        return includeHeight;
    }

    /**
     * 27.12: ноги чужого игрока в режиме лазания - по скорости с его клиента. По сдвигу за тик считать нельзя: на корабле
     * и штуке мы сами ставим его в точку постройки (anchorRemote), и собственного шага в этом сдвиге не видно.
     * The legs of another climbing player go by the speed from his client. The shift per tick cannot be used: on a ship or a
     * contraption we put him at his point of the structure ourselves (anchorRemote), and his own step is not seen in it.
     */
    @Inject(method = "calculateEntityAnimation", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$remoteLegs(boolean includeHeight, CallbackInfo ci) {
        if ((Object) this instanceof Player p && p.level().isClientSide && !p.isLocalPlayer() && !p.isPassenger()) {
            com.catstope.gravityclimb.climb.ClimbState s = ClimbLogic.state(p);
            if (s.active()) {
                p.walkAnimation.update(s.netLegs / com.catstope.gravityclimb.climb.ClimbState.LEGS_SCALE, 1.0F);
                ci.cancel();
            }
        }
    }

    /**
     * tickHeadTurn(): тело поворачивается по движению вдоль поверхности, а не по X/Z мира.
     * tickHeadTurn(): the body turns by the movement along the surface, not by the world's X/Z.
     */
    @ModifyVariable(method = "tickHeadTurn", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private float gravityApiCat$bodyYaw(float yaw) {
        if ((Object) this instanceof Player p) {
            return ClimbLogic.localBodyYaw(p, yaw);
        }
        return yaw;
    }

    /**
     * Прыжок в воде/лаве (aiStep -> jumpInFluid) прибавляет скорость по Y мира. При своей гравитации -
     * та же прибавка по её оси, к «верху» гравитации.
     * A jump in water or lava (aiStep -> jumpInFluid) adds speed along the world's Y. With own gravity - the same addition
     * along its axis, towards the "up" of gravity.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;jumpInFluid(Lnet/neoforged/neoforge/fluids/FluidType;)V"))
    private void gravityApiCat$jumpInFluid(LivingEntity self, net.neoforged.neoforge.fluids.FluidType type,
                                           com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        Vec3 before = self.getDeltaMovement();
        original.call(self, type);
        if (self instanceof Player p) {
            p.setDeltaMovement(com.catstope.gravityclimb.climb.GravityLogic.reorientImpulse(p, before, p.getDeltaMovement()));
        }
    }
}
