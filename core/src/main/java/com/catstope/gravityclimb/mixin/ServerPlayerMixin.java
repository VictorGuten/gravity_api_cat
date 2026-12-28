package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.GravityLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Миксин в ServerPlayer: урон от падения при своей гравитации считается по её оси, а не по высоте мира.
 *
 * Как устроено в ванили: после каждого шага игрока сервер вызывает doCheckFallDamage(dx, dy, dz, onGround), а тот -
 * родительский Player.checkFallDamage(dy, onGround, блок под ногами, его позиция): копит высоту падения и наносит
 * урон при посадке. Свой ServerPlayer.checkFallDamage в игре пустой, поэтому вызвать расчёт «со стороны» нельзя -
 * здесь подменяются только его аргументы: сдвиг вдоль гравитации и блок «под ногами» по гравитации.
 *
 * Mixin into ServerPlayer: fall damage with own gravity is counted along its axis, not by the world's height.
 *
 * How it works in vanilla: after every step of the player the server calls doCheckFallDamage(dx, dy, dz, onGround), and that
 * calls the parent Player.checkFallDamage(dy, onGround, block underfoot, its position): it accumulates the fall height and
 * deals damage on landing. The game's own ServerPlayer.checkFallDamage is empty, so the computation cannot be called "from
 * outside" - only its arguments are replaced here: the shift along gravity and the block "underfoot" by gravity.
 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {

    private static final String CHECK_FALL =
            "Lnet/minecraft/world/entity/player/Player;checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V";

    /**
     * Сдвиг игрока за этот шаг и касание земли - запоминаются в начале doCheckFallDamage.
     * The player's shift in this step and touching the ground - remembered at the start of doCheckFallDamage.
     */
    @Unique
    private double gravityApiCat$dx, gravityApiCat$dy, gravityApiCat$dz;
    @Unique
    private boolean gravityApiCat$onGround;

    /**
     * Начало doCheckFallDamage: запомнить сдвиг (в подменённом вызове ниже доступны только его собственные аргументы).
     * Start of doCheckFallDamage: remember the shift (in the replaced call below only its own arguments are available).
     */
    @Inject(method = "doCheckFallDamage", at = @At("HEAD"))
    private void gravityApiCat$rememberMove(double dx, double dy, double dz, boolean onGround, CallbackInfo ci) {
        this.gravityApiCat$dx = dx;
        this.gravityApiCat$dy = dy;
        this.gravityApiCat$dz = dz;
        this.gravityApiCat$onGround = onGround;
    }

    /**
     * Сдвиг за шаг: вместо Y мира - вдоль «вверх» своей гравитации (отрицательный - падение к «полу»).
     * The shift per step: instead of the world's Y - along the "up" of own gravity (negative - falling to the "floor").
     */
    @ModifyArg(method = "doCheckFallDamage", at = @At(value = "INVOKE", target = CHECK_FALL), index = 0)
    private double gravityApiCat$fallAlong(double dy) {
        return GravityLogic.fallMovement((ServerPlayer) (Object) this, this.gravityApiCat$dx, this.gravityApiCat$dy,
                this.gravityApiCat$dz, this.gravityApiCat$onGround);
    }

    /**
     * Блок под ногами - по своей гравитации.
     * The block underfoot - by own gravity.
     */
    @ModifyArg(method = "doCheckFallDamage", at = @At(value = "INVOKE", target = CHECK_FALL), index = 2)
    private BlockState gravityApiCat$fallState(BlockState state) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        BlockPos pos = GravityLogic.fallBlock(self);
        return pos == null ? state : self.level().getBlockState(pos);
    }

    /**
     * Позиция этого блока.
     * The position of this block.
     */
    @ModifyArg(method = "doCheckFallDamage", at = @At(value = "INVOKE", target = CHECK_FALL), index = 3)
    private BlockPos gravityApiCat$fallPos(BlockPos pos) {
        BlockPos own = GravityLogic.fallBlock((ServerPlayer) (Object) this);
        return own == null ? pos : own;
    }
}
