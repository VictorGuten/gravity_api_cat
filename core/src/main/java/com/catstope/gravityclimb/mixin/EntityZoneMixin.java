package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.zone.GravityZone;
import com.catstope.gravityclimb.zone.MobGravity;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 25.12: зоны гравитации для сущностей (не игроков и не мобов): тяжесть, «земля», высота падения и блок под ногами - по зоне.
 * Gravity zones for entities (not players and not mobs): gravity, "ground", fall height and the block underfoot - by the
 * zone.
 */
@Mixin(Entity.class)
public abstract class EntityZoneMixin implements GravityField.Holder {

    @Unique
    private static final String gravityClimb$KEY = "GravityClimbPull";
    @Unique
    private static final String gravityClimb$UP_KEY = "GravityClimbUp";

    /**
     * Действующая гравитация и тик сущности, на который она найдена (чтобы не искать зону по нескольку раз).
     * The gravity in effect and the entity tick it was found for (so as not to look for the zone several times).
     */
    @Unique
    private GravityField.Pull gravityClimb$pull;
    @Unique
    private int gravityClimb$pullTick = -1;
    /**
     * Своя гравитация (команда, API); null - обычная.
     * Own gravity (command, API); null - normal.
     */
    @Unique
    private GravityField.Pull gravityClimb$own;
    @Unique
    private GravityField.Turn gravityClimb$turn;
    /**
     * «Верх» повёрнутой лодки или вагонетки; null - стоит ровно.
     * The "up" of a turned boat or minecart; null - stands straight.
     */
    @Unique
    private Direction gravityClimb$up;
    @Unique
    private Direction gravityClimb$local;
    /**
     * Сдвиг за последний шаг вдоль «вверх» зоны (отрицательный - падение).
     * The shift of the last step along the zone's "up" (negative - falling).
     */
    @Unique
    private double gravityClimb$fallStep;

    @Override
    public GravityField.Pull gravityClimb$pull() {
        Entity self = (Entity) (Object) this;
        if (this.gravityClimb$pullTick != self.tickCount) {
            this.gravityClimb$pullTick = self.tickCount;
            GravityZone z = self.isPassenger() ? null : GravityField.at(self.level(), self.getBoundingBox().getCenter());
            this.gravityClimb$pull = z != null ? new GravityField.Pull(z.direction(), z.strength())
                    : self.isPassenger() ? null : this.gravityClimb$own;
        }
        return this.gravityClimb$pull;
    }

    @Override
    public GravityField.Pull gravityClimb$own() {
        return this.gravityClimb$own;
    }

    @Override
    public void gravityClimb$setOwn(GravityField.Pull pull) {
        this.gravityClimb$own = pull;
        this.gravityClimb$pullTick = -1; // пересчитать сразу / recompute at once
    }

    @Override
    public Direction gravityClimb$up() {
        return this.gravityClimb$up;
    }

    @Override
    public void gravityClimb$setUp(Direction up) {
        this.gravityClimb$up = up;
    }

    @Override
    public Direction gravityClimb$local() {
        return this.gravityClimb$local;
    }

    @Override
    public void gravityClimb$setLocal(Direction up) {
        this.gravityClimb$local = up;
    }

    @Shadow private Vec3 position;
    @Shadow private BlockPos blockPosition;
    @Shadow private AABB bb;

    @Override
    public void gravityClimb$standIn(Vec3 at, BlockPos block, AABB box) {
        this.position = at;
        this.blockPosition = block;
        this.bb = box;
    }

    // --- мобы (MobGravity) ---
    // --- mobs (MobGravity) ---

    /**
     * Сила гравитации зоны или своя - множитель ванильной (предметы и лодки считают силу сами).
     * Gravity strength of the zone or own - a multiplier of the vanilla one (items and boats count the strength themselves).
     */
    @Inject(method = "getGravity", at = @At("RETURN"), cancellable = true)
    private void gravityClimb$mobStrength(CallbackInfoReturnable<Double> cir) {
        if ((Object) this instanceof LivingEntity living) {
            GravityField.Pull pull = GravityField.of(living);
            if (pull != null) {
                cir.setReturnValue(cir.getReturnValue() * pull.strength());
            }
        }
    }

    /**
     * Шаг моба: внутри ванильной физики в «ровных» координатах сам сдвиг делаем в мире.
     * A mob's step: inside vanilla physics in "straight" coordinates the shift itself is made in the world.
     */
    @WrapMethod(method = "move")
    private void gravityClimb$localMove(MoverType type, Vec3 asked, Operation<Void> original) {
        if (this.gravityClimb$local == null) {
            original.call(type, asked);
        } else {
            MobGravity.move((Entity) (Object) this, this.gravityClimb$local, type, asked, (t, v) -> original.call(t, v));
        }
    }

    /**
     * Шаг на ступеньку - вдоль своего «верха».
     * Stepping up - along its own "up".
     */
    @WrapMethod(method = "collide")
    private Vec3 gravityClimb$mobCollide(Vec3 asked, Operation<Vec3> original) {
        Entity self = (Entity) (Object) this;
        Direction up = MobGravity.physicsUp(self);
        return up == Direction.UP || asked.lengthSqr() == 0.0 ? original.call(asked) : MobGravity.collide(self, up, asked);
    }

    /**
     * Глаза - вдоль своего «верха».
     * Eyes - along its own "up".
     */
    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$eye(CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null) {
            Entity self = (Entity) (Object) this;
            cir.setReturnValue(self.position().add(GravityField.vec(this.gravityClimb$up).scale(self.getEyeHeight())));
        }
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$eyeFrame(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null) {
            Entity self = (Entity) (Object) this;
            cir.setReturnValue(self.getPosition(partialTick).add(GravityField.vec(this.gravityClimb$up).scale(self.getEyeHeight())));
        }
    }

    @Inject(method = "getEyeY", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$eyeY(CallbackInfoReturnable<Double> cir) {
        if (this.gravityClimb$up != null) {
            cir.setReturnValue(((Entity) (Object) this).getEyePosition().y);
        }
    }

    /**
     * Взгляд (углы у моба - относительно его «пола»).
     * The look (a mob's angles are relative to its "floor").
     */
    @Inject(method = "calculateViewVector", at = @At("RETURN"), cancellable = true)
    private void gravityClimb$view(float xRot, float yRot, CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null && this.gravityClimb$local == null) {
            // внутри local() и взгляд «ровный» (рывок верблюда)
            // inside local() the look is "straight" too (a camel's dash)
            cir.setReturnValue(VehicleGravity.turn(this.gravityClimb$up, cir.getReturnValue()));
        }
    }

    /**
     * Точки «внутри тела» (частицы, прицел в грудь) - по настоящему хитбоксу.
     * Points "inside the body" (particles, aiming at the chest) - by the real hitbox.
     */
    @Inject(method = "getX(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$insideX(double part, CallbackInfoReturnable<Double> cir) {
        if (this.gravityClimb$up != null) {
            AABB b = ((Entity) (Object) this).getBoundingBox();
            cir.setReturnValue((b.minX + b.maxX) * 0.5 + b.getXsize() * part);
        }
    }

    @Inject(method = "getY(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$insideY(double part, CallbackInfoReturnable<Double> cir) {
        if (this.gravityClimb$up != null) {
            AABB b = ((Entity) (Object) this).getBoundingBox();
            cir.setReturnValue(b.minY + b.getYsize() * part);
        }
    }

    @Inject(method = "getZ(D)D", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$insideZ(double part, CallbackInfoReturnable<Double> cir) {
        if (this.gravityClimb$up != null) {
            AABB b = ((Entity) (Object) this).getBoundingBox();
            cir.setReturnValue((b.minZ + b.maxZ) * 0.5 + b.getZsize() * part);
        }
    }

    /**
     * Удушение - только если в блоке сами глаза: ваниль проверяет плоский квадрат, у моба на стене он цепляет стену.
     * Suffocation - only if the eyes themselves are in a block: vanilla checks a flat square, and for a mob on a wall it
     * catches the wall.
     */
    @Inject(method = "isInWall", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$mobInWall(CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (this.gravityClimb$up != null && !self.noPhysics) {
            Vec3 eye = self.getEyePosition();
            BlockPos pos = BlockPos.containing(eye);
            BlockState state = self.level().getBlockState(pos);
            cir.setReturnValue(state.isSuffocating(self.level(), pos)
                    && state.getCollisionShape(self.level(), pos).toAabbs().stream().anyMatch(b -> b.move(pos).contains(eye)));
        }
    }

    /**
     * Хитбокс повёрнутой лодки: от днища вдоль своего «верха».
     * Hitbox of a turned boat: from the bottom along its own "up".
     */
    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$vehicleBox(CallbackInfoReturnable<AABB> cir) {
        if (this.gravityClimb$up != null) {
            Entity self = (Entity) (Object) this;
            cir.setReturnValue(ClimbLogic.orientedBox(self.position(), this.gravityClimb$up, self.getBbWidth(), self.getBbHeight()));
        }
    }

    /**
     * Освещение повёрнутой лодки и вагонетки - по её середине.
     * Light of a turned boat and minecart - by its middle.
     */
    @Inject(method = "getLightProbePosition", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$light(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null) {
            cir.setReturnValue(VehicleGravity.lightPoint((Entity) (Object) this, this.gravityClimb$up, partialTick));
        }
    }

    /**
     * Освещённость у глаз (по ней мобы горят днём): ваниль берёт X и Z от ног - у моба на стене это внутри стены.
     * Light at the eyes (mobs burn in daylight by it): vanilla takes X and Z from the feet - for a mob on a wall this is
     * inside the wall.
     */
    @WrapOperation(method = "getLightLevelDependentMagicValue", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;containing(DDD)Lnet/minecraft/core/BlockPos;"))
    private BlockPos gravityClimb$eyeLight(double x, double y, double z, Operation<BlockPos> original) {
        return this.gravityClimb$up == null ? original.call(x, y, z) : BlockPos.containing(((Entity) (Object) this).getEyePosition());
    }

    /**
     * Место пассажира в повёрнутой лодке (у живых существ - LivingZoneMixin).
     * The passenger's place in a turned boat (for living creatures - LivingZoneMixin).
     */
    @Inject(method = "getPassengerRidingPosition", at = @At("RETURN"), cancellable = true)
    private void gravityClimb$seat(Entity passenger, CallbackInfoReturnable<Vec3> cir) {
        if (this.gravityClimb$up != null) {
            Vec3 at = ((Entity) (Object) this).position();
            cir.setReturnValue(at.add(VehicleGravity.turn(this.gravityClimb$up, cir.getReturnValue().subtract(at))));
        }
    }

    /**
     * ...и насколько пассажир сидит ниже него.
     * ...and how much lower than it the passenger sits.
     */
    @WrapOperation(method = "positionRider(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity$MoveFunction;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getVehicleAttachmentPoint(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 gravityClimb$sitting(Entity passenger, Entity vehicle, Operation<Vec3> original) {
        Vec3 v = original.call(passenger, vehicle);
        return this.gravityClimb$up == null ? v : VehicleGravity.turn(this.gravityClimb$up, v);
    }

    @Override
    public GravityField.Turn gravityClimb$turn() {
        if (this.gravityClimb$turn == null) {
            this.gravityClimb$turn = new GravityField.Turn();
        }
        return this.gravityClimb$turn;
    }

    /**
     * Своя гравитация сохраняется вместе с сущностью (и переходит с ней в другое измерение).
     * Own gravity is saved together with the entity (and goes with it to another dimension).
     */
    @Inject(method = "saveWithoutId", at = @At("HEAD"))
    private void gravityClimb$saveOwn(CompoundTag tag, CallbackInfoReturnable<CompoundTag> cir) {
        if (this.gravityClimb$own != null) {
            CompoundTag t = new CompoundTag();
            t.putByte("Direction", (byte) this.gravityClimb$own.direction().get3DDataValue());
            t.putDouble("Strength", this.gravityClimb$own.strength());
            tag.put(gravityClimb$KEY, t);
        }
        if (this.gravityClimb$up != null) {
            tag.putByte(gravityClimb$UP_KEY, (byte) this.gravityClimb$up.get3DDataValue());
        }
    }

    @Inject(method = "load", at = @At("HEAD"))
    private void gravityClimb$loadOwn(CompoundTag tag, CallbackInfo ci) {
        if (tag.contains(gravityClimb$UP_KEY) && VehicleGravity.turns((Entity) (Object) this)) {
            // позицию ваниль прочитает следом
            // vanilla will read the position next
            Direction up = Direction.from3DDataValue(tag.getByte(gravityClimb$UP_KEY));
            this.gravityClimb$up = up == Direction.UP ? null : up;
        }
        if (tag.contains(gravityClimb$KEY, Tag.TAG_COMPOUND)) {
            CompoundTag t = tag.getCompound(gravityClimb$KEY);
            GravityField.setOwn((Entity) (Object) this, Direction.from3DDataValue(t.getByte("Direction")), t.getDouble("Strength"));
        }
    }

    /**
     * Тяжесть: направление и сила зоны вместо «вниз».
     * Gravity: the direction and the strength of the zone instead of "down".
     */
    @Inject(method = "applyGravity", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$zoneGravity(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        GravityField.Pull z = GravityField.of(self);
        if (z != null) {
            self.setDeltaMovement(self.getDeltaMovement().add(GravityField.vec(z.direction()).scale(self.getGravity() * z.strength())));
            ci.cancel();
        }
    }

    /**
     * После шага: «на земле», если упёрлась по направлению зоны (ваниль смотрит только вниз).
     * After a step: "on ground" if it ran into something in the zone's direction (vanilla looks only down).
     */
    @WrapOperation(method = "move", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;setOnGroundWithMovement(ZLnet/minecraft/world/phys/Vec3;)V"))
    private void gravityClimb$zoneGround(Entity self, boolean ground, Vec3 moved, Operation<Void> original,
                                         @Local(argsOnly = true) Vec3 asked) {
        Direction g = GravityField.sideways(self);
        if (g == null) {
            original.call(self, ground, moved);
            return;
        }
        Vec3 down = GravityField.vec(g);
        double want = asked.dot(down), got = moved.dot(down);
        boolean landed = want > 0.0 && got < want - 1.0E-5;
        this.gravityClimb$fallStep = -got;
        self.setOnGround(landed);
        if (landed) {
            Vec3 v = self.getDeltaMovement();
            self.setDeltaMovement(v.subtract(down.scale(Math.max(v.dot(down), 0.0))));
        }
    }

    /**
     * Высота падения - вдоль гравитации зоны (по ней бьёт наковальня).
     * Fall height - along the zone's gravity (an anvil hits by it).
     */
    @ModifyArg(method = "move", index = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V"))
    private double gravityClimb$zoneFall(double dy) {
        return GravityField.sideways((Entity) (Object) this) == null ? dy : this.gravityClimb$fallStep;
    }

    /**
     * Блок «под ногами» (трение льда и т.п.) - по направлению зоны.
     * The block "underfoot" (ice friction and so on) - in the zone's direction.
     */
    @Inject(method = "getOnPos(F)Lnet/minecraft/core/BlockPos;", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$zoneUnder(float offset, CallbackInfoReturnable<BlockPos> cir) {
        Entity self = (Entity) (Object) this;
        Direction g = GravityField.sideways(self);
        if (g != null) {
            cir.setReturnValue(GravityField.blockUnder(self, g, offset));
        }
    }
}
