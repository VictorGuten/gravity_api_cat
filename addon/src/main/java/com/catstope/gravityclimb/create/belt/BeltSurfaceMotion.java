package com.catstope.gravityclimb.create.belt;

import com.catstope.gravityclimb.climb.SurfaceMotions;
import com.simibubi.create.content.kinetics.belt.BeltBlock;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import com.simibubi.create.content.kinetics.belt.BeltSlope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 20.12: лента конвейера Create везёт прилипшего игрока (/climb) по любой своей грани - можно кататься по кругу.
 * Лента крутится как колесо вокруг оси, поперечной к ней (ось = «вверх» x направление хода ленты сверху).
 * Скорость на грани - касательная к этому вращению: сверху вперёд по ходу ленты, на переднем торце вниз,
 * снизу назад, на заднем торце вверх; на боковинах (нормаль вдоль оси) - ноль. Та же формула подходит для
 * наклонных и вертикальных лент. Величина скорости - как у Create (getBeltMovementSpeed, блоков за тик).
 * Наклонная лента (20.12, 2): её коллизия - ступеньки, и найденная нормаль - «пол ступеньки». Тогда берём настоящую
 * нормаль полотна (наклон 45° к направлению ленты), с той стороны, где игрок. Лента на боку - пока не везёт.
 * Класс грузится только с установленным Create.
 */
public final class BeltSurfaceMotion {
    private BeltSurfaceMotion() {}

    /** Подключить ленту к ядру (GravityClimbCreate, если Create установлен). */
    public static void init() {
        SurfaceMotions.register(new SurfaceMotions.Provider() {
            @Override
            public Vec3 motion(Player player, BlockPos pos, BlockState state, Vec3 normal) {
                return BeltSurfaceMotion.motion(player, pos, state, normal);
            }

            @Override
            public Vec3 rollAxis(Player player, BlockPos pos, BlockState state) {
                return BeltSurfaceMotion.rollAxis(state);
            }
        });
    }

    /**
     * 20.12: настоящая нормаль полотна наклонной ленты (UPWARD/DOWNWARD) со стороны игрока или null.
     * Коллизия наклонной ленты - ступеньки: найденная нормаль скакала (верх ступеньки / её угол), камера и модель
     * дёргались, хитбокс метался между «пол» и «стена». На торцах (нормаль вдоль ленты) - null: там обычный перекат.
     */
    static Vec3 slopeNormal(BlockState state, Vec3 found) {
        if (!(state.getBlock() instanceof BeltBlock)) {
            return null;
        }
        BeltSlope slope = state.getValue(BeltBlock.SLOPE);
        if (slope != BeltSlope.UPWARD && slope != BeltSlope.DOWNWARD) {
            return null;
        }
        Vec3 top = slopeTop(state, slope);
        double side = found.dot(top);
        if (side > 0.3) {
            return top;
        }
        if (side < -0.3) {
            return top.scale(-1.0);
        }
        return null;
    }

    /** Нормаль верхней стороны полотна наклонной ленты (полотно поднимается к HORIZONTAL_FACING при UPWARD). */
    private static Vec3 slopeTop(BlockState state, BeltSlope slope) {
        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        Direction bf = state.getValue(BeltBlock.HORIZONTAL_FACING);
        Vec3 along = new Vec3(bf.getStepX(), 0.0, bf.getStepZ()).add(slope == BeltSlope.UPWARD ? up : up.scale(-1.0)).normalize();
        return up.subtract(along.scale(up.dot(along))).normalize();
    }

    /**
     * 26.12: лента Create, кроме наклонной. Для лент на корабле (SableSurfaces): наклонные там пока не везут, для них нужна
     * ровная плита, как в мире (BeltSlopeSurfaces).
     * A Create belt, except a sloped one. For belts on a ship (SableSurfaces): sloped ones do not carry there yet, they need a flat
     * slab as in the world (BeltSlopeSurfaces).
     */
    public static boolean isFlatBelt(BlockState state) {
        if (!(state.getBlock() instanceof BeltBlock)) {
            return false;
        }
        BeltSlope slope = state.getValue(BeltBlock.SLOPE);
        return slope != BeltSlope.UPWARD && slope != BeltSlope.DOWNWARD;
    }

    /**
     * 26.12: ось, вокруг которой крутится горизонтальная или вертикальная лента. Наклонные считает BeltSlopeSurfaces, а у ленты на
     * боку кругом ходить негде - для них null.
     * The axis a horizontal or vertical belt runs around. Sloped ones are handled by BeltSlopeSurfaces, and on a belt lying on its
     * side there is nowhere to go around - null for them.
     */
    private static Vec3 rollAxis(BlockState state) {
        if (!(state.getBlock() instanceof BeltBlock) || state.getValue(BeltBlock.SLOPE) == BeltSlope.SIDEWAYS) {
            return null;
        }
        Direction facing = state.getValue(BeltBlock.HORIZONTAL_FACING);
        return new Vec3(0.0, 1.0, 0.0).cross(new Vec3(facing.getStepX(), 0.0, facing.getStepZ()));
    }

    private static Vec3 motion(Player player, BlockPos pos, BlockState state, Vec3 normal) {
        if (!(state.getBlock() instanceof BeltBlock)) {
            return null;
        }
        BlockEntity be = player.level().getBlockEntity(pos);
        if (!(be instanceof BeltBlockEntity belt)) {
            return null;
        }
        float speed = Math.abs(belt.getBeltMovementSpeed());
        if (speed < 1.0E-5F) {
            return null;
        }
        BeltSlope slope = state.getValue(BeltBlock.SLOPE);
        if (slope == BeltSlope.SIDEWAYS) {
            return null;
        }
        Direction facing = belt.getMovementFacing();
        Vec3 forward = new Vec3(facing.getStepX(), facing.getStepY(), facing.getStepZ());
        Vec3 up = new Vec3(0.0, 1.0, 0.0);
        Vec3 axis = up.cross(forward); // ось вращения ленты
        Vec3 n = normal;
        // 26.12: у наклонной ленты сюда попадает только кубик на конце (BeltSlopeSurfaces.Joint.cube): везёт как колесо, по своей грани
        // for a sloped belt only the cube at its end gets here (BeltSlopeSurfaces.Joint.cube): it carries like a wheel, along its face
        Vec3 tangent = axis.cross(n);
        double len = tangent.length();
        if (len < 0.2) {
            return null; // боковина ленты: вдоль оси вращения скорости нет
        }
        return tangent.scale(speed / len);
    }
}
