package com.catstope.gravityclimb.mixin;

import com.catstope.gravityclimb.client.CloudParticles;
import com.catstope.gravityclimb.zone.CloudFlow;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 25.12: облако зелья растекается по «полу» своей гравитации, а на границе зон - частями (CloudFlow).
 * A potion cloud spreads over the "floor" of its gravity, and at zone borders - in parts (CloudFlow).
 */
@Mixin(AreaEffectCloud.class)
public abstract class AreaEffectCloudMixin {
    @Unique
    private List<CloudFlow.Part> gravityClimb$parts = List.of();

    /**
     * Клиент: частицы по частям облака.
     * Client: particles by the parts of the cloud.
     */
    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;tick()V", shift = At.Shift.AFTER), cancellable = true)
    private void gravityClimb$particles(CallbackInfo ci) {
        AreaEffectCloud self = (AreaEffectCloud) (Object) this;
        if (self.level().isClientSide) {
            List<CloudFlow.Part> parts = CloudFlow.parts(self, self.getRadius());
            if (!parts.isEmpty()) {
                CloudParticles.tick(self, parts);
                ci.cancel();
            }
        }
    }

    /**
     * Сервер: кого задело - по частям облака.
     * Server: who is touched - by the parts of the cloud.
     */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<LivingEntity> gravityClimb$victims(Level level, Class<LivingEntity> type, AABB box, Operation<List<LivingEntity>> original) {
        AreaEffectCloud self = (AreaEffectCloud) (Object) this;
        this.gravityClimb$parts = CloudFlow.parts(self, self.getRadius());
        if (this.gravityClimb$parts.isEmpty()) {
            return original.call(level, type, box);
        }
        return original.call(level, type, CloudFlow.box(this.gravityClimb$parts)).stream()
                .filter(e -> CloudFlow.affects(this.gravityClimb$parts, e)).toList();
    }

    /**
     * Расстояние уже проверено по частям - ванильную проверку по X и Z мира пропускаем.
     * The distance has already been checked by parts - the vanilla check by the world's X and Z is skipped.
     */
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getX()D"))
    private double gravityClimb$x(LivingEntity victim, Operation<Double> original) {
        return this.gravityClimb$parts.isEmpty() ? original.call(victim) : ((AreaEffectCloud) (Object) this).getX();
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getZ()D"))
    private double gravityClimb$z(LivingEntity victim, Operation<Double> original) {
        return this.gravityClimb$parts.isEmpty() ? original.call(victim) : ((AreaEffectCloud) (Object) this).getZ();
    }
}
