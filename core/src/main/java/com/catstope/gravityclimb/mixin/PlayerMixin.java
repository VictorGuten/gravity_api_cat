package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.ClimberAccess;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.nbt.CompoundTag;

/**
 * Миксин в Player: хранит ClimbState, сохраняет его в файл игрока и правит проверки позы и защиты Shift.
 * Mixin into Player: holds ClimbState, saves it to the player file and corrects the pose checks and the sneaking edge
 * protection.
 */
@Mixin(Player.class)
public abstract class PlayerMixin implements ClimberAccess {

    /**
     * 25.12: брошенный предмет вылетает от настоящих глаз и по взгляду, а не над точкой ног (на стене - «из-под ног»).
     * A thrown item flies out of the real eyes along the look, not above the feet point (on a wall that was "from under the
     * feet").
     */
    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;", at = @At("RETURN"))
    private void gravityClimb$throwFromEyes(net.minecraft.world.item.ItemStack stack, boolean around, boolean named,
                                            CallbackInfoReturnable<net.minecraft.world.entity.item.ItemEntity> cir) {
        net.minecraft.world.entity.item.ItemEntity item = cir.getReturnValue();
        Player self = (Player) (Object) this;
        Vec3 up = item == null ? null : ClimbLogic.localToWorld(self, 0.0, 1.0, 0.0);
        if (up == null) {
            return;
        }
        Vec3 v = item.getDeltaMovement();
        item.setPos(self.getEyePosition().subtract(up.scale(0.3)));
        item.setOldPosAndRot();
        item.setDeltaMovement(ClimbLogic.localToWorld(self, v.x, v.y, v.z));
    }

    /**
     * 21.12: дотягиваюсь ли до игрока на штуке Create - меряем до его повёрнутого хитбокса.
     * Whether a player on a Create contraption can be reached - measured to his turned hitbox.
     */
    @Inject(method = "canInteractWithEntity(Lnet/minecraft/world/entity/Entity;D)Z", at = @At("HEAD"), cancellable = true)
    private void gravityClimb$realReach(net.minecraft.world.entity.Entity target, double extra, CallbackInfoReturnable<Boolean> cir) {
        ClimbLogic.AlignedBox real = ClimbLogic.realBox(target);
        if (real != null) {
            Player self = (Player) (Object) this;
            cir.setReturnValue(!target.isRemoved() && self.canInteractWithEntity(
                    com.catstope.gravityclimb.climb.MovingSurfaces.worldBounds(real.surface(), real.local()), extra));
        }
    }
    @Unique
    private ClimbState gravityApiCat$climbState;

    /**
     * Данные лазания (создаются лениво: конструктор Entity вызывает методы раньше инициализации полей).
     * Climbing data (created lazily: the Entity constructor calls methods before the fields are initialized).
     */
    @Override
    public ClimbState gravityApiCat$getClimbState() {
        if (gravityApiCat$climbState == null) {
            gravityApiCat$climbState = new ClimbState();
        }
        return gravityApiCat$climbState;
    }

    /**
     * Проверки позы (стоять/присесть/ползти) - по повёрнутому хитбоксу, а не по вертикальному.
     * Pose checks (stand / crouch / crawl) use the turned hitbox, not the vertical one.
     */
    @Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$poseFits(Pose pose, CallbackInfoReturnable<Boolean> cir) {
        ClimbState s = gravityApiCat$climbState;
        if (s != null && s.active() && s.netPose != null && (Object) this instanceof net.minecraft.server.level.ServerPlayer
                && (pose == Pose.STANDING || pose == Pose.CROUCHING || pose == Pose.SWIMMING)) {
            // 27.12: сервер место не проверяет, а верит клиенту: ровный по миру хитбокс углом задевал палубу корабля, и
            // другие видели игрока лежащим. Помещается всё, что не выше позы, выбранной клиентом.
            // the server does not check the room but trusts the client: the world-straight hitbox caught the ship's deck
            // with a corner, and the others saw the player lying. Whatever is not taller than the client's pose fits.
            cir.setReturnValue(s.netPose == Pose.SWIMMING ? pose == Pose.SWIMMING
                    : s.netPose != Pose.CROUCHING || pose != Pose.STANDING);
            return;
        }
        if (s != null && ClimbLogic.stepHandlesContraptions((Player) (Object) this)) {
            // 19.12: на штуке Create - по нашей повёрнутой коробке (иначе в узком месте у штуки не включалась «ползущая» поза)
            // on a Create contraption - by our turned box (otherwise the crawling pose did not turn on in a narrow place
            // near it)
            Player self = (Player) (Object) this;
            EntityDimensions d = self.getDimensions(pose);
            cir.setReturnValue(ClimbLogic.alignedFitsPose(self, d.width(), d.height()));
            return;
        }
        if (s != null && s.boxAxis != Direction.UP) {
            Player self = (Player) (Object) this;
            EntityDimensions d = self.getDimensions(pose);
            cir.setReturnValue(self.level().noCollision(self,
                    ClimbLogic.orientedBox(self.position(), s.boxAxis, d.width(), d.height()).deflate(1.0E-7)));
        }
    }

    /**
     * Сохранение игрока в файл: дописываем данные лазания (режим, ось хитбокса, рамку),
     * чтобы после перезахода игрок остался на стене или потолке, а не упал.
     * Saving the player to the file: add the climbing data (mode, hitbox axis, frame), so that after rejoining the player
     * stays on the wall or ceiling and does not fall.
     */
    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void gravityApiCat$saveClimb(CompoundTag tag, CallbackInfo ci) {
        if (gravityApiCat$climbState != null) {
            gravityApiCat$climbState.save(tag);
        }
    }

    /**
     * Загрузка игрока из файла: читаем данные лазания. Ваниль сразу после этого перестраивает хитбокс
     * (reapplyPosition), и он получается уже повёрнутым по сохранённой оси.
     * Loading the player from the file: read the climbing data. Vanilla rebuilds the hitbox right after this
     * (reapplyPosition), and it is already turned along the saved axis.
     */
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void gravityApiCat$loadClimb(CompoundTag tag, CallbackInfo ci) {
        gravityApiCat$getClimbState().load(tag);
    }

    /**
     * Ванильная защита Shift от падения работает по вертикали мира - на стенах и потолке выключаем.
     * The vanilla sneaking protection from falling works along the world's vertical - turned off on walls and ceilings.
     */
    @Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$noEdgeBackOff(Vec3 movement, MoverType type, CallbackInfoReturnable<Vec3> cir) {
        if (gravityApiCat$climbState != null && ClimbLogic.blocksEdgeBackOff((Player) (Object) this)) {
            cir.setReturnValue(movement);
            return;
        }
        // 26.12: лента Create на полу: через торец с Shift пускаем, с боковин держим
        // a Create belt on the floor: over the end Shift lets through, at the sides it holds
        Vec3 overBelt = gravityApiCat$climbState == null ? null : ClimbLogic.sneakOnFloorBelt((Player) (Object) this, movement);
        if (overBelt != null) {
            cir.setReturnValue(overBelt);
        }
    }

    /**
     * travel(): своя гравитация в полёте креатива, на элитрах, в воде и лаве (GravityLogic.specialTravel).
     * Перехват именно в Player.travel: ванильный полёт после LivingEntity.travel правит скорость по Y мира.
     * travel(): custom gravity in creative flight, with elytra, in water and lava (GravityLogic.specialTravel). Hooked in
     * Player.travel on purpose: after LivingEntity.travel vanilla flight changes the speed along the world's Y.
     */
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$gravityTravel(Vec3 input, CallbackInfo ci) {
        if (com.catstope.gravityclimb.climb.GravityLogic.specialTravel((Player) (Object) this, input)) {
            ci.cancel();
        }
    }
}
