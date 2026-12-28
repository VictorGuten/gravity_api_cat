package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Миксин в ExperienceOrb (сфера опыта): сферы летят в лазающего игрока сразу, а не кружат рядом.
 *
 * Зачем: ваниль тянет сферу к точке «ноги + половина высоты глаз ВВЕРХ ПО МИРУ». На полу это середина тела.
 * На стене ноги - точка на стене, тело торчит вбок, а точка получается сбоку от тела у края зоны подбора:
 * сферы кружат вокруг. На потолке эта точка вообще внутри блока потолка: сферы упираются в него и толпятся.
 * Ещё на потолке сферам надо лететь вверх против своей тяжести, а ваниль тянет слабо (на 4 блоках слабее тяжести).
 *
 * Что делаем, только пока игрок лазает (рамка повёрнута), на полу всё как в ванилле:
 * 1. точка, к которой тянется сфера, - центр хитбокса игрока (он повёрнут вместе с игроком);
 * 2. пока сфера тянется к лазающему игроку ближе 8 блоков, тяжесть на неё не действует - как магнит.
 * Работает на сервере (там решается, где сфера) и одинаково на клиенте (там сфера предсказывается между пакетами).
 *
 * Mixin into ExperienceOrb: orbs fly to a climbing player at once instead of circling nearby.
 *
 * Why: vanilla pulls an orb to the point "feet + half the eye height UP THE WORLD". On the floor it is the middle of the
 * body. On a wall the feet are a point on the wall, the body sticks out sideways, and the point turns out to be beside the
 * body at the edge of the pickup area: orbs circle around. On a ceiling this point is inside the ceiling block: orbs run
 * into it and crowd. Besides, on a ceiling orbs must fly up against their own gravity, and vanilla pulls weakly (at 4 blocks
 * weaker than gravity).
 *
 * What we do, only while the player climbs (the frame is turned); on the floor everything is as in vanilla:
 * 1. the point an orb is drawn to is the centre of the player's hitbox (it is turned together with the player);
 * 2. while an orb is drawn to a climbing player closer than 8 blocks, gravity does not act on it - like a magnet.
 *
 * Works on the server (it decides where the orb is) and the same way on the client (the orb is predicted there between
 * packets).
 */
@Mixin(ExperienceOrb.class)
public abstract class ExperienceOrbMixin extends Entity {

    /**
     * Конструктор-заглушка: миксин наследует Entity только чтобы вызывать его защищённый applyGravity().
     * A stub constructor: the mixin extends Entity only to call its protected applyGravity().
     */
    protected ExperienceOrbMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Shadow
    private Player followingPlayer;

    /**
     * Лазает ли игрок (рамка не ровная).
     * Whether the player is climbing (the frame is not straight).
     */
    @Unique
    private static boolean gravityApiCat$climbing(Player player) {
        return ClimbLogic.localToWorld(player, 0.0, 1.0, 0.0) != null;
    }

    /**
     * Ваниль: player.getX() - X точки притяжения. У лазающего - X центра хитбокса.
     * Vanilla: player.getX() - X of the attraction point. For a climbing player - X of the hitbox centre.
     */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getX()D"))
    private double gravityApiCat$targetX(Player player) {
        return gravityApiCat$climbing(player) ? player.getBoundingBox().getCenter().x : player.getX();
    }

    /**
     * Ваниль: player.getY() + getEyeHeight() / 2 - высота точки притяжения. У лазающего - центр хитбокса,
     * поэтому возвращаем центр минус то, что ваниль прибавит сама (половину высоты глаз).
     * Vanilla: player.getY() + getEyeHeight() / 2 - height of the attraction point. For a climbing player it is the hitbox
     * centre, so we return the centre minus what vanilla will add itself (half the eye height).
     */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getY()D"))
    private double gravityApiCat$targetY(Player player) {
        if (!gravityApiCat$climbing(player)) {
            return player.getY();
        }
        return player.getBoundingBox().getCenter().y - player.getEyeHeight() / 2.0;
    }

    /**
     * Ваниль: player.getZ() - Z точки притяжения. У лазающего - Z центра хитбокса.
     * Vanilla: player.getZ() - Z of the attraction point. For a climbing player - Z of the hitbox centre.
     */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getZ()D"))
    private double gravityApiCat$targetZ(Player player) {
        return gravityApiCat$climbing(player) ? player.getBoundingBox().getCenter().z : player.getZ();
    }

    /**
     * Тяжесть сферы: не действует, пока сфера тянется к лазающему игроку ближе 8 блоков (как дальность ванили).
     * Иначе к игроку на потолке сферы с пола не долетают - падают обратно.
     * Gravity of an orb: does not act while the orb is drawn to a climbing player closer than 8 blocks (the vanilla range).
     * Otherwise orbs from the floor do not reach a player on the ceiling and fall back.
     */
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ExperienceOrb;applyGravity()V"))
    private void gravityApiCat$gravity(ExperienceOrb orb) {
        Player player = this.followingPlayer;
        if (player != null && !player.isSpectator() && !player.isDeadOrDying() && gravityApiCat$climbing(player)) {
            Vec3 center = player.getBoundingBox().getCenter();
            if (orb.position().distanceToSqr(center) < 64.0) {
                return; // магнит: без тяжести / a magnet: no gravity
            }
        }
        // ванильная тяжесть (наш вызов не перехватывается - перехвачен только вызов в tick)
        // vanilla gravity (our call is not intercepted - only the call in tick is)
        this.applyGravity();
    }
}
