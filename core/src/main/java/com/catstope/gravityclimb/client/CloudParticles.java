package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.mixin.client.ParticleAccessor;
import com.catstope.gravityclimb.zone.CloudFlow;
import com.catstope.gravityclimb.zone.VehicleGravity;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.phys.Vec3;

/**
 * 25.12: частицы облака зелья в зоне: лежат на каждой части облака и поднимаются от её «пола», а не по Y мира.
 * Particles of a potion cloud in a zone: they lie on each part of the cloud and rise from its "floor", not along the world's
 * Y.
 */
public final class CloudParticles {
    private CloudParticles() {}

    public static void tick(AreaEffectCloud cloud, List<CloudFlow.Part> parts) {
        RandomSource r = cloud.getRandom();
        ParticleOptions options = cloud.getParticle();
        boolean potion = options.getType() == ParticleTypes.ENTITY_EFFECT;
        if (cloud.isWaiting()) {
            // ещё не растеклось: пара завитков в середине, как в ванилле
            // has not spread yet: a couple of swirls in the middle, as in vanilla
            if (r.nextBoolean()) {
                return;
            }
            CloudFlow.Part main = parts.get(0);
            CloudFlow.Part spot = new CloudFlow.Part(main.centre(), main.up(), 0.2);
            for (int i = 0; i < 2; i++) {
                ParticleOptions o = potion && r.nextBoolean() ? ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, -1) : options;
                spawn(cloud, o, spot.point(r.nextDouble() * Math.PI * 2.0, r.nextDouble()), main.up(), new Vec3(0.0, potion ? 0.03 : 0.0, 0.0));
            }
            return;
        }
        for (CloudFlow.Part part : parts) {
            int n = Mth.ceil(Math.PI * part.radius() * part.radius());
            for (int i = 0; i < n; i++) {
                Vec3 at = part.point(r.nextDouble() * Math.PI * 2.0, r.nextDouble());
                if (CloudFlow.owns(cloud.level(), parts, part, at)) {
                    double side = potion ? 0.05 : 0.15;
                    spawn(cloud, options, at, part.up(), new Vec3((0.5 - r.nextDouble()) * side, potion ? 0.03 : 0.01, (0.5 - r.nextDouble()) * side));
                }
            }
        }
    }

    /**
     * speed - в «ровных» координатах части.
     * speed - in the part's "straight" coordinates.
     */
    private static void spawn(AreaEffectCloud cloud, ParticleOptions options, Vec3 at, Direction up, Vec3 speed) {
        if (up == Direction.UP) {
            boolean potion = options.getType() == ParticleTypes.ENTITY_EFFECT;
            cloud.level().addAlwaysVisibleParticle(options, at.x, at.y, at.z, potion ? 0.0 : speed.x, potion ? 0.0 : speed.y, potion ? 0.0 : speed.z);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ParticleStatus amount = mc.options.particles().get();
        // настройка «Частицы» и дальность - как в ванилле
        // the "Particles" option and the distance - as in vanilla
        if (mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(at) > 1024.0
                || amount == ParticleStatus.MINIMAL && cloud.getRandom().nextInt(15) != 0
                || amount == ParticleStatus.DECREASED && cloud.getRandom().nextInt(3) == 0) {
            return;
        }
        Particle p = mc.particleEngine.createParticle(options, at.x, at.y, at.z, 0.0, 0.0, 0.0);
        if (p != null) {
            Vec3 v = VehicleGravity.turn(up, speed);
            p.setParticleSpeed(v.x, v.y, v.z);
            // иначе завитки уплывали бы вверх по миру
            // otherwise the swirls would drift up the world
            ((ParticleAccessor) p).gravityClimb$setGravity(0.0F);
        }
    }
}
