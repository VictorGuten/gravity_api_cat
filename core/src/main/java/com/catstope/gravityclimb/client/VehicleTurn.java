package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * Поворот картинки лодки и вагонетки к их «верху»: плавно, вокруг середины хитбокса.
 * Turning the picture of a boat and a minecart to their "up": smoothly, around the middle of the hitbox.
 */
public final class VehicleTurn {
    private VehicleTurn() {}

    public static void apply(Entity vehicle, float partialTick, PoseStack pose) {
        Direction up = VehicleGravity.up(vehicle) == null ? Direction.UP : VehicleGravity.up(vehicle);
        Quaternionf turn = GravityField.renderTurn(vehicle, up, partialTick);
        if (turn == null) {
            return;
        }
        float half = vehicle.getBbHeight() * 0.5F;
        Vec3 middle = GravityField.vec(up).scale(half);
        pose.translate(middle.x, middle.y, middle.z);
        pose.mulPose(turn);
        pose.translate(0.0F, -half, 0.0F);
    }
}
