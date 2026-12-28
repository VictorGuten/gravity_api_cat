package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.climb.ClimbLogic;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Миксин в Projectile: лук, снежки, трезубец и т.п. летят туда, куда реально смотрит
 * лазающий игрок, и стартуют от его глаз.
 * Mixin into Projectile: bows, snowballs, tridents and the like fly where a climbing player really looks and start at his
 * eyes.
 */
@Mixin(Projectile.class)
public abstract class ProjectileMixin {

    @Shadow
    public abstract void shoot(double x, double y, double z, float velocity, float inaccuracy);

    /**
     * shootFromRotation(): направление выстрела - локальные углы, повёрнутые рамкой; старт от глаз.
     * shootFromRotation(): the shot direction is the local angles turned by the frame; the start is at the eyes.
     */
    @Inject(method = "shootFromRotation", at = @At("HEAD"), cancellable = true)
    private void gravityApiCat$shoot(Entity shooter, float xRot, float yRot, float zOffset, float velocity, float inaccuracy,
                                     CallbackInfo ci) {
        if (!(shooter instanceof Player p)) {
            return;
        }
        float deg = Mth.DEG_TO_RAD;
        double x = -Mth.sin(yRot * deg) * Mth.cos(xRot * deg);
        double y = -Mth.sin((xRot + zOffset) * deg);
        double z = Mth.cos(yRot * deg) * Mth.cos(xRot * deg);
        Vec3 dir = ClimbLogic.localToWorld(p, x, y, z);
        if (dir == null) {
            return;
        }
        // старт от настоящих глаз (ваниль берёт X/Z ног и высоту глаз, а на стене это внутри стены)
        // spawn at the real eyes (vanilla uses feet X/Z + eye height, which on a wall is inside the wall)
        ClimbLogic.placeAtEyes((Entity) (Object) this, p);
        this.shoot(dir.x, dir.y, dir.z, velocity, inaccuracy);
        Vec3 known = shooter.getKnownMovement();
        Entity self = (Entity) (Object) this;
        self.setDeltaMovement(self.getDeltaMovement().add(known.x, shooter.onGround() ? 0.0 : known.y, known.z));
        ci.cancel();
    }
}
