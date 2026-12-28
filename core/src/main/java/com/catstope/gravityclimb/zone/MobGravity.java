package com.catstope.gravityclimb.zone;

import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 25.12: мобы со своей гравитацией - тело и ходьба.
 *
 * Простыми словами (идея автора - не писать свою логику, а повернуть ванильную): перед шагом скорость моба переводится в
 * «ровные» координаты, ванильный код считает ходьбу, прыжок, трение, воду и лестницы как на обычном полу, а сам сдвиг и итоговая
 * скорость поворачиваются обратно в мир. Поворот тела - VehicleGravity («верх» хранится так же, как у лодки).
 * Поиск путей - MobPaths.
 *
 * Mobs with their own gravity - body and walking.
 *
 * In plain words (the author's idea: do not write our own logic but turn the vanilla one): before a step the mob's speed is
 * converted to "straight" coordinates, vanilla code computes walking, jumping, friction, water and ladders as on an ordinary
 * floor, and the shift itself and the resulting speed are turned back to the world. Turning the body - VehicleGravity ("up"
 * is stored the same way as for a boat). Pathfinding - MobPaths.
 */
public final class MobGravity {
    private MobGravity() {}

    /**
     * Наземные мобы. Летающие, водные и боссы двигаются по-своему - отдельный шаг.
     * Ground mobs. Flying and water mobs and bosses move in their own way - a separate step.
     */
    public static boolean supports(LivingEntity e) {
        return !(e instanceof Player || e instanceof FlyingMob || e instanceof FlyingAnimal || e instanceof AmbientCreature
                || e instanceof WaterAnimal || e instanceof Allay || e instanceof Vex || e instanceof Guardian
                || e instanceof Shulker || e instanceof EnderDragon || e instanceof WitherBoss);
    }

    /**
     * «Верх» для физики: против действующей гравитации (тело могло ещё не повернуться, если не хватило места).
     * The "up" for physics: against the gravity in effect (the body may not have turned yet if there was no room).
     */
    public static Direction physicsUp(Entity e) {
        if (!(e instanceof LivingEntity) || e instanceof Player) {
            return Direction.UP;
        }
        Direction g = GravityField.sideways(e);
        return g == null ? Direction.UP : g.getOpposite();
    }

    /**
     * Выполнить ванильный кусок физики в «ровных» координатах.
     * Run a piece of vanilla physics in "straight" coordinates.
     */
    public static void local(Entity e, Runnable vanilla) {
        Direction up = physicsUp(e);
        GravityField.Holder h = (GravityField.Holder) e;
        if (up == Direction.UP || h.gravityClimb$local() != null) {
            vanilla.run();
            return;
        }
        e.setDeltaMovement(VehicleGravity.unturn(up, e.getDeltaMovement()));
        h.gravityClimb$setLocal(up);
        try {
            vanilla.run();
        } finally {
            h.gravityClimb$setLocal(null);
            e.setDeltaMovement(VehicleGravity.turn(up, e.getDeltaMovement()));
        }
    }

    /**
     * Сдвиг внутри local(): сам шаг - в мире (блоки, поршни, эффекты), до и после него - «ровные» координаты.
     * The shift inside local(): the step itself is in the world (blocks, pistons, effects), before and after it - "straight"
     * coordinates.
     */
    public static void move(Entity e, Direction up, MoverType type, Vec3 asked, java.util.function.BiConsumer<MoverType, Vec3> vanilla) {
        GravityField.Holder h = (GravityField.Holder) e;
        Vec3 before = e.position();
        h.gravityClimb$setLocal(null);
        e.setDeltaMovement(VehicleGravity.turn(up, e.getDeltaMovement()));
        try {
            vanilla.accept(type, VehicleGravity.turn(up, asked));
        } finally {
            e.setDeltaMovement(VehicleGravity.unturn(up, e.getDeltaMovement()));
            h.gravityClimb$setLocal(up);
        }
        Vec3 moved = VehicleGravity.unturn(up, e.position().subtract(before));
        e.horizontalCollision = Math.abs(asked.x - moved.x) > 1.0E-5 || Math.abs(asked.z - moved.z) > 1.0E-5;
        e.verticalCollision = Math.abs(asked.y - moved.y) > 1.0E-5;
        e.verticalCollisionBelow = e.verticalCollision && asked.y < 0.0;
    }

    /**
     * Столкновения и шаг на ступеньку - вдоль своего «верха» (ваниль шагает вверх по миру).
     * Collisions and stepping up - along the mob's own "up" (vanilla steps up the world).
     */
    public static Vec3 collide(Entity e, Direction up, Vec3 asked) {
        AABB box = e.getBoundingBox();
        Vec3 n = GravityField.vec(up);
        Vec3 along = n.scale(asked.dot(n));
        Vec3 across = asked.subtract(along);
        Vec3 a = clip(e, along, box);
        Vec3 b = clip(e, across, box.move(a));
        Vec3 plain = a.add(b);
        double step = e.maxUpStep();
        boolean landed = asked.dot(n) < 0.0 && a.distanceToSqr(along) > 1.0E-10;
        if (step <= 0.0 || !(landed || e.onGround()) || b.distanceToSqr(across) < 1.0E-10) {
            return plain;
        }
        AABB from = landed ? box.move(a) : box;
        Vec3 rise = clip(e, n.scale(step), from);
        Vec3 over = clip(e, across, from.move(rise));
        if (over.lengthSqr() <= b.lengthSqr() + 1.0E-7) {
            return plain;
        }
        Vec3 drop = clip(e, rise.reverse(), from.move(rise).move(over));
        Vec3 total = rise.add(over).add(drop);
        return landed ? a.add(total) : total;
    }

    private static Vec3 clip(Entity e, Vec3 v, AABB box) {
        if (v.lengthSqr() < 1.0E-14) {
            return Vec3.ZERO;
        }
        List<VoxelShape> others = e.level().getEntityCollisions(e, box.expandTowards(v));
        return Entity.collideBoundingBox(e, v, box, e.level(), others);
    }

    // ------------------------------------------------------------------------------------------
    // взгляд и направление движения
    // look and movement direction

    /**
     * Вектор из мира в «ровные» координаты тела моба.
     * A vector from the world to the "straight" coordinates of the mob's body.
     */
    public static Vec3 toBody(Entity e, Vec3 v) {
        Direction up = VehicleGravity.up(e);
        return up == null ? v : VehicleGravity.unturn(up, v);
    }

    /**
     * Насколько моб сдвинулся вдоль своего «пола» за тик.
     * How far the mob moved along its "floor" in a tick.
     */
    public static double walked(Entity e) {
        Vec3 d = toBody(e, new Vec3(e.getX() - e.xo, e.getY() - e.yo, e.getZ() - e.zo));
        return Math.sqrt(d.x * d.x + d.z * d.z);
    }

    public static float yaw(Vec3 body) {
        return (float) (Mth.atan2(body.z, body.x) * Mth.RAD_TO_DEG) - 90.0F;
    }

    public static float pitch(Vec3 body) {
        return (float) -(Mth.atan2(body.y, Math.sqrt(body.x * body.x + body.z * body.z)) * Mth.RAD_TO_DEG);
    }

    /**
     * Откуда ударили - вдоль «пола» моба (ваниль даёт только X и Z мира).
     * Where the hit came from - along the mob's "floor" (vanilla gives only the world's X and Z).
     */
    public static Vec3 knockFrom(LivingEntity e, Direction up, double x, double z) {
        var source = e.getLastDamageSource();
        Vec3 at = source == null ? null : source.getSourcePosition();
        Vec3 world = at == null ? new Vec3(x, 0.0, z) : at.subtract(e.getBoundingBox().getCenter());
        return VehicleGravity.unturn(up, world);
    }
}
