package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import com.catstope.gravityclimb.climb.MovingSurfaces;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Миксин в Entity: глаза, взгляд, хитбокс и множитель скорости блока для лазающего игрока.
 * Через эти методы работает всё, что целится: обводка блока, удары, предметы, проверки сервера.
 * Mixin into Entity: eyes, look, hitbox and the block speed factor for a climbing player. Everything that aims works through
 * these methods: the block outline, hits, items, server checks.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {

    /**
     * getEyePosition(): настоящие глаза.
     * getEyePosition(): the real eyes.
     */
    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$eye(CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof Player p) {
            Vec3 eye = ClimbLogic.eyePosition(p, 1.0F);
            if (eye != null) {
                cir.setReturnValue(eye);
            }
        }
    }

    /**
     * getEyePosition(partialTick): настоящие глаза между тиками.
     * getEyePosition(partialTick): the real eyes between ticks.
     */
    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$eyePartial(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof Player p) {
            Vec3 eye = ClimbLogic.eyePosition(p, partialTick);
            if (eye != null) {
                cir.setReturnValue(eye);
            }
        }
    }

    /**
     * isInWall(): «голова в блоке» (урон удушения) для лазающего игрока - только если настоящие глаза внутри блока.
     *
     * Зачем: ваниль ставит вокруг глаз ГОРИЗОНТАЛЬНЫЙ (по миру) квадрат шириной 80% хитбокса и проверяет,
     * задевает ли он блок. У лазающего глаза повёрнуты вместе с поверхностью, а у маленьких моделей и моделей
     * с низкими глазами (паук) мод опускает глаза почти к поверхности, чтобы камера не лезла в блоки. У угла
     * блока или на стене этот горизонтальный квадрат упирался в соседнюю стену - игрока душило без причины.
     * Здесь проверяется крошечная коробка (как толщина ванильного квадрата) ровно в точке настоящих глаз.
     * На полу с ровной рамкой - ваниль.
     *
     * isInWall(): "head in a block" (suffocation damage) for a climbing player - only if the real eyes are inside a block.
     * Why: vanilla puts around the eyes a square HORIZONTAL in the world, 80% of the hitbox width, and checks whether it
     * touches a block. A climbing player's eyes are turned together with the surface, and for small models and models with
     * low eyes (a spider) the mod lowers the eyes almost to the surface so that the camera does not get into blocks. At a
     * block corner or on a wall this horizontal square ran into the neighbouring wall - the player suffocated for no reason.
     * Here a tiny box (as thick as the vanilla square) is checked exactly at the real eyes. On the floor with a straight
     * frame - vanilla.
     */
    @Inject(method = "isInWall", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$inWall(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof Player p) || p.noPhysics) {
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        if (s.wallGrace > 0) {
            // 25.12: прыжок со стены на стену - на время переворота не душит (счётчик ведёт сервер)
            // a jump from wall to wall - no suffocation during the flip (the server keeps the counter)
            cir.setReturnValue(false);
            return;
        }
        if (!s.isVisualActive() || (ClimbState.isIdentity(s.frame) && s.boxAxis == Direction.UP)) {
            return;
        }
        AABB box = AABB.ofSize(p.getEyePosition(), 1.0E-6, 1.0E-6, 1.0E-6);
        cir.setReturnValue(BlockPos.betweenClosedStream(box).anyMatch(pos -> {
            BlockState state = p.level().getBlockState(pos);
            return !state.isAir() && state.isSuffocating(p.level(), pos)
                    && Shapes.joinIsNotEmpty(state.getCollisionShape(p.level(), pos).move(pos.getX(), pos.getY(), pos.getZ()),
                    Shapes.create(box), BooleanOp.AND);
        }));
    }

    /**
     * getEyeY(): высота настоящих глаз (используется, например, при спавне снарядов).
     * getEyeY(): height of the real eyes (used, for example, when spawning projectiles).
     */
    @Inject(method = "getEyeY", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$eyeY(CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof Player p) {
            Vec3 eye = ClimbLogic.eyePosition(p, 1.0F);
            if (eye != null) {
                cir.setReturnValue(eye.y);
            }
        }
    }

    /**
     * 31.12: updateFluidOnEyes(): в воде ли глаза. Ваниль берёт высоту глаз, а X и Z - от ног. На стене точка ног лежит на грани
     * блока, и к западу и северу от берега игра проверяла сам берег: прилипание не отключалось, а воздух не тратился.
     * Берём X и Z настоящих глаз.
     * updateFluidOnEyes(): whether the eyes are in a liquid. Vanilla takes the eye height, but X and Z from the feet. On a wall
     * the feet point lies on a block face, and to the west and north of a shore the game checked the shore itself: climbing did
     * not turn off and air was not spent. We take X and Z of the real eyes.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "updateFluidOnEyes", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$fluidAtEyes(double x, double y, double z,
                                              com.llamalad7.mixinextras.injector.wrapoperation.Operation<BlockPos> original) {
        if ((Object) this instanceof Player p) {
            Vec3 eye = ClimbLogic.eyePosition(p, 1.0F);
            if (eye != null) {
                return original.call(eye.x, y, eye.z);
            }
        }
        return original.call(x, y, z);
    }

    /**
     * calculateViewVector(): направление взгляда, повёрнутое рамкой.
     * calculateViewVector(): the look direction turned by the frame.
     */
    @Inject(method = "calculateViewVector", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$view(float xRot, float yRot, CallbackInfoReturnable<Vec3> cir) {
        if ((Object) this instanceof Player p) {
            Vec3 v = ClimbLogic.viewVector(p, xRot, yRot);
            if (v != null) {
                cir.setReturnValue(v);
            }
        }
    }

    /**
     * getBlockSpeedFactor(): на стенах 1.0, замедление применяется вдоль поверхности в tryTravel.
     * getBlockSpeedFactor(): 1.0 on walls, the slowdown is applied along the surface in tryTravel.
     */
    @Inject(method = "getBlockSpeedFactor", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$speedFactor(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.overridesSpeedFactor(p)) {
            // вместо этого применяется вдоль поверхности в ClimbLogic.tryTravel
            // applied along the surface in ClimbLogic.tryTravel instead
            cir.setReturnValue(1.0F);
        }
    }

    /**
     * 20.12: точки «внутри сущности» getX/getY/getZ(доля) - ваниль считает их от ног по ширине и росту, как у стоящего.
     * Ими пользуются частицы зелий и урона, прицел мобов (скелет целится в getY(1/3)) и т.п. У повёрнутого игрока
     * (хитбокс не стоит вертикально) берём их по настоящей коробке в мире: X и Z - от её центра, Y - от её низа.
     * У стоящего вертикально результат тот же, что у ванили.
     * Points "inside the entity" getX/getY/getZ(fraction) - vanilla counts them from the feet by width and height, as for
     * one standing. They are used by potion and damage particles, by mobs' aim (a skeleton aims at getY(1/3)) and so on. For
     * a turned player (the hitbox does not stand upright) they are taken from the real box in the world: X and Z - from its
     * centre, Y - from its bottom. For one standing upright the result is the same as in vanilla.
     */
    @Inject(method = "getX(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$boxX(double scale, CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.state(p).boxAxis != Direction.UP) {
            AABB b = p.getBoundingBox();
            cir.setReturnValue((b.minX + b.maxX) * 0.5 + b.getXsize() * scale);
        }
    }

    @Inject(method = "getY(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$boxY(double scale, CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.state(p).boxAxis != Direction.UP) {
            AABB b = p.getBoundingBox();
            cir.setReturnValue(b.minY + b.getYsize() * scale);
        }
    }

    @Inject(method = "getZ(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$boxZ(double scale, CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.state(p).boxAxis != Direction.UP) {
            AABB b = p.getBoundingBox();
            cir.setReturnValue((b.minZ + b.maxZ) * 0.5 + b.getZsize() * scale);
        }
    }

    /**
     * lerpMotion(): скорость от сервера (пакет движения: урон, отбрасывание). Прилипшего игрока не отрывает
     * от поверхности и не тянет вниз по миру - только чуть сдвигает вдоль неё (ClimbLogic.filterServerMotion).
     * lerpMotion(): speed from the server (a motion packet: damage, knockback). It does not tear an attached player off the
     * surface or pull him down the world - only shifts him slightly along it (ClimbLogic.filterServerMotion).
     */
    @Inject(method = "lerpMotion", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$serverMotion(double x, double y, double z, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object) this instanceof Player p) {
            Vec3 v = ClimbLogic.filterServerMotion(p, new Vec3(x, y, z));
            if (v != null) {
                p.setDeltaMovement(v);
                ci.cancel();
            }
        }
    }

    /**
     * makeBoundingBox(): полноразмерный хитбокс, повёрнутый к поверхности шагами по 90 градусов.
     * makeBoundingBox(): a full-size hitbox turned to the surface in steps of 90 degrees.
     */
    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$box(CallbackInfoReturnable<AABB> cir) {
        if ((Object) this instanceof Player p) {
            ClimbState s = ClimbLogic.state(p);
            if (s.boxAxis != Direction.UP) {
                cir.setReturnValue(ClimbLogic.orientedBox(p.position(), s.boxAxis, p.getBbWidth(), p.getBbHeight()));
            }
        }
    }

    /**
     * move() начало: для F3 запомнить позицию до движения (только свой игрок в режиме лазания).
     * move() start: remember the position before the movement for F3 (only the local player in climbing mode).
     */
    @Inject(method = "move", at = @At("HEAD"))
    private void gravityApiCat$moveStart(net.minecraft.world.entity.MoverType type, Vec3 movement, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object) this instanceof Player p && p.level().isClientSide && p.isLocalPlayer() && ClimbLogic.state(p).active()) {
            ClimbLogic.state(p).debugMoveStart = p.position();
        }
    }

    /**
     * move() конец: для F3 - сколько просили и сколько на самом деле сдвинулись.
     * move() end: for F3 - how much was asked and how much we really moved.
     */
    @Inject(method = "move", at = @At("RETURN"))
    private void gravityApiCat$moveEnd(net.minecraft.world.entity.MoverType type, Vec3 movement, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        if ((Object) this instanceof Player p && p.level().isClientSide && p.isLocalPlayer()) {
            ClimbState s = ClimbLogic.state(p);
            if (s.active() && s.debugMoveStart != null) {
                s.debugAsked = s.debugAsked.add(movement);
                s.debugMoved = s.debugMoved.add(p.position().subtract(s.debugMoveStart));
                s.debugMoveStart = null;
            }
        }
    }

    /**
     * move(): у игрока на стене/потолке движущейся структуры (штука Create) обрезать движение о её блоки,
     * как ваниль обрезает его о блоки мира. Без этого прилипание вдавливало игрока в штуку.
     * move(): for a player on a wall or ceiling of a moving structure (a Create contraption) clip the movement against its
     * blocks, as vanilla clips it against world blocks. Without this sticking pressed the player into the contraption.
     */
    @ModifyVariable(method = "move", at = @At("HEAD"), argsOnly = true)
    private Vec3 gravityApiCat$clipMoving(Vec3 movement) {
        if ((Object) this instanceof Player p && ClimbLogic.clipsMoving(p)) {
            Vec3 n = ClimbLogic.state(p).surfaceNormal;
            // с постройкой, к которой прилип, - повёрнутым хитбоксом (ровным относительно неё), с остальными - мировым
            // with the structure he is attached to - the turned hitbox (straight relative to it), with the others - the
            // world one
            Vec3 clipped = MovingSurfaces.clip(p, p.getBoundingBox(), movement, n, ClimbLogic.alignedForClip(p));
            if (clipped.distanceToSqr(movement) > 1.0E-14) {
                // упёрлись: убрать скорость «внутрь поверхности», иначе прилипание копило бы её
                // ran into it: remove the speed "into the surface", otherwise sticking would pile it up
                Vec3 v = p.getDeltaMovement();
                double into = v.dot(n);
                if (into < 0.0) {
                    p.setDeltaMovement(v.subtract(n.scale(into)));
                }
            }
            return clipped;
        }
        if ((Object) this instanceof Player p && ClimbLogic.clipsJoint(p)) {
            return MovingSurfaces.clipJoint(p, p.getBoundingBox(), movement); // 21.12: стык с наклонной лентой / a joint with a sloped belt
        }
        return movement;
    }

    /**
     * 22.12: «блок под ногами» (getOnPos) у игрока на стене/потолке - по его собственному низу, а не по низу мира.
     * Отсюда берут блок звук шагов, частицы бега, прыжок и чары на обувь.
     * The "block underfoot" (getOnPos) of a player on a wall or ceiling - along his own down, not the world's. Step sounds,
     * sprint particles, jumping and boot enchantments take the block from here.
     */
    @Inject(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$underFeet(float depth, CallbackInfoReturnable<BlockPos> cir) {
        if ((Object) this instanceof Player p) {
            BlockPos pos = com.catstope.gravityclimb.climb.UnderFeet.current(p);
            if (pos != null) {
                cir.setReturnValue(pos);
            }
        }
    }

    /**
     * 22.12: move() сообщает блоку «на тебя наступили», когда игрок упёрся вниз по Y мира. На стене это касание боком,
     * а настоящему блоку под ногами сообщаем сами (UnderFeet.step) - здесь пропускаем, чтобы не вышло дважды.
     * move() tells the block "you were stepped on" when the player ran into something down the world's Y. On a wall this is
     * a sideways touch, and we tell the real block underfoot ourselves (UnderFeet.step) - skipped here so that it does not
     * happen twice.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;stepOn(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/entity/Entity;)V"))
    private void gravityClimb$stepOn(net.minecraft.world.level.block.Block block, net.minecraft.world.level.Level level, BlockPos pos,
                                     BlockState state, Entity self, com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (!(self instanceof Player p) || !com.catstope.gravityclimb.climb.UnderFeet.handles(p)) {
            original.call(block, level, pos, state, self);
        }
    }

    /**
     * 22.12: move(), упёрся по Y мира: ваниль просит блок погасить вертикальную скорость (слизь - подбросить).
     * Прилипшему к стене/потолку просто гасим её: подбрасывать по Y мира его нельзя.
     * move(), ran into something along the world's Y: vanilla asks the block to cancel the vertical speed (slime - to toss).
     * For a player attached to a wall or ceiling we just cancel it: he must not be tossed along the world's Y.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/Block;updateEntityAfterFallOn(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;)V"))
    private void gravityClimb$landOn(net.minecraft.world.level.block.Block block, net.minecraft.world.level.BlockGetter level, Entity self,
                                     com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (self instanceof Player p && com.catstope.gravityclimb.climb.UnderFeet.handles(p)) {
            Vec3 v = p.getDeltaMovement();
            p.setDeltaMovement(v.x, 0.0, v.z);
        } else {
            original.call(block, level, self);
        }
    }

    /**
     * 22.12: звук шагов. Ваниль играет его, только если игрок «на земле», а на стене и потолке move() так не считает.
     * Step sound. Vanilla plays it only if the player is "on ground", and on walls and ceilings move() does not think so.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "vibrationAndSoundEffectsFromBlock", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;onGround()Z"))
    private boolean gravityClimb$stepSound(boolean ground) {
        return ground || ((Object) this instanceof Player p && com.catstope.gravityclimb.climb.UnderFeet.handles(p));
    }

    /**
     * 22.12: шаги, которые слышат другие игроки, считает сервер, и путь он меряет только по X/Z мира - как на лестнице,
     * добавляем и Y. У своего игрока на клиенте путь вдоль стены считает ClimbLogic.fixWalkAndBob.
     * Steps heard by other players are counted by the server, and it measures the path only by the world's X/Z - as on a
     * ladder, we add Y as well. For the local player on the client the path along a wall is counted by
     * ClimbLogic.fixWalkAndBob.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;isStateClimbable(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean gravityClimb$stepDistance(boolean climbable) {
        return climbable || ((Object) this instanceof Player p && !p.level().isClientSide && com.catstope.gravityclimb.climb.UnderFeet.handles(p));
    }

    /**
     * 22.12: дождь на повёрнутом игроке - по середине тела. Точка ног на стене лежит внутри блока, «дождя нет»,
     * и трезубец с Тягуном не срабатывал.
     * Rain on a turned player - by the middle of the body. On a wall the feet point lies inside a block, "no rain", and the
     * Riptide trident did not work.
     */
    @Inject(method = "isInRain", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$rain(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Player p && ClimbLogic.state(p).boxAxis != Direction.UP) {
            cir.setReturnValue(com.catstope.gravityclimb.climb.OwnDown.inRain(p));
        }
    }

    /**
     * 21.12: блоки, о которые ваниль обрезает движение: у стыка наклонной ленты - без её ступенек (ClimbLogic.filterColliders).
     * Blocks against which vanilla clips the movement: at a sloped belt joint - without its steps
     * (ClimbLogic.filterColliders).
     */
    @Inject(method = "collectColliders", at = @At("RETURN"), cancellable = true, require = 0)
    private static void gravityClimb$jointColliders(Entity entity,
            net.minecraft.world.level.Level level, java.util.List<net.minecraft.world.phys.shapes.VoxelShape> collisions, AABB area,
            CallbackInfoReturnable<java.util.List<net.minecraft.world.phys.shapes.VoxelShape>> cir) {
        if (entity instanceof Player p) {
            java.util.List<net.minecraft.world.phys.shapes.VoxelShape> filtered = ClimbLogic.filterColliders(p, area, cir.getReturnValue());
            if (filtered != null) {
                cir.setReturnValue(filtered);
            }
        }
    }
}
