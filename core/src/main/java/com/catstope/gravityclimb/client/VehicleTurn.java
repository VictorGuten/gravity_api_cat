package com.catstope.gravityclimb.client;

import com.catstope.gravityclimb.zone.GravityField;
import com.catstope.gravityclimb.zone.VehicleGravity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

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

    /**
     * 31.12: отменить apply: дальше рисуем снова по осям мира (поводок).
     * Undo apply: from here we draw along the world axes again (a leash).
     */
    public static void undo(Entity e, float partialTick, PoseStack pose) {
        Direction up = VehicleGravity.up(e) == null ? Direction.UP : VehicleGravity.up(e);
        Quaternionf turn = GravityField.renderTurn(e, up, partialTick);
        if (turn == null) {
            return;
        }
        float half = e.getBbHeight() * 0.5F;
        Vec3 middle = GravityField.vec(up).scale(half);
        pose.translate(0.0F, half, 0.0F);
        pose.mulPose(turn.conjugate(new Quaternionf()));
        pose.translate(-middle.x, -middle.y, -middle.z);
    }

    /**
     * 31.12: точка на модели (от ног, по её собственным осям) -> то же место в мире, от позиции сущности.
     * A point on the model (from the feet, along its own axes) -> the same place in the world, from the entity's position.
     */
    public static Vec3 point(Entity e, float partialTick, Vec3 own) {
        Direction up = VehicleGravity.up(e) == null ? Direction.UP : VehicleGravity.up(e);
        Quaternionf turn = GravityField.renderTurn(e, up, partialTick);
        if (turn == null) {
            return own;
        }
        float half = e.getBbHeight() * 0.5F;
        Vector3f v = turn.transform(new Vector3f((float) own.x, (float) own.y - half, (float) own.z));
        return GravityField.vec(up).scale(half).add(v.x, v.y, v.z);
    }
}
