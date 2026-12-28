package com.catstope.gravityclimb.zone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 25.12: «повёрнутая картинка мира» для ванильного поиска путей (идея автора). Поиск спрашивает блоки и столкновения в «ровных»
 * координатах, где «пол» моба внизу, а здесь каждый вопрос переводится в настоящий мир. Блок у ног моба - (0, 100, 0).
 * A "turned picture of the world" for vanilla pathfinding (the author's idea). The search asks about blocks and collisions
 * in "straight" coordinates, where the mob's "floor" is below, and here every question is translated to the real world. The
 * block at the mob's feet is (0, 100, 0).
 */
public final class TurnedRegion extends PathNavigationRegion {
    private static final int BASE = 100;

    private final PathNavigationRegion real;
    private final Direction up;
    private final BlockPos origin;

    public TurnedRegion(Level level, PathNavigationRegion real, Direction up, BlockPos origin) {
        super(level, origin, origin);
        this.real = real;
        this.up = up;
        this.origin = origin;
    }

    // --- перевод координат ---
    // --- converting coordinates ---

    public BlockPos toWorld(BlockPos local) {
        Vec3 d = VehicleGravity.turn(this.up, new Vec3(local.getX(), local.getY() - BASE, local.getZ()));
        return this.origin.offset((int) Math.round(d.x), (int) Math.round(d.y), (int) Math.round(d.z));
    }

    public BlockPos toLocal(BlockPos world) {
        BlockPos o = world.subtract(this.origin);
        Vec3 d = VehicleGravity.unturn(this.up, new Vec3(o.getX(), o.getY(), o.getZ()));
        return new BlockPos((int) Math.round(d.x), (int) Math.round(d.y) + BASE, (int) Math.round(d.z));
    }

    /**
     * Поворот вокруг середины блока origin: так блоки переходят точно в блоки.
     * A turn around the middle of the block origin: this way blocks turn exactly into blocks.
     */
    public Vec3 toWorld(Vec3 local) {
        return Vec3.atCenterOf(this.origin).add(VehicleGravity.turn(this.up, local.subtract(0.5, BASE + 0.5, 0.5)));
    }

    public Vec3 toLocal(Vec3 world) {
        return VehicleGravity.unturn(this.up, world.subtract(Vec3.atCenterOf(this.origin))).add(0.5, BASE + 0.5, 0.5);
    }

    public AABB toWorld(AABB local) {
        return new AABB(this.toWorld(new Vec3(local.minX, local.minY, local.minZ)), this.toWorld(new Vec3(local.maxX, local.maxY, local.maxZ)));
    }

    public AABB toLocal(AABB world) {
        return new AABB(this.toLocal(new Vec3(world.minX, world.minY, world.minZ)), this.toLocal(new Vec3(world.maxX, world.maxY, world.maxZ)));
    }

    // --- ответы поиску путей ---
    // --- answers for the pathfinder ---

    @Override
    public BlockState getBlockState(BlockPos local) {
        return this.real.getBlockState(this.toWorld(local));
    }

    @Override
    public FluidState getFluidState(BlockPos local) {
        return this.real.getFluidState(this.toWorld(local));
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos local) {
        return this.real.getBlockEntity(this.toWorld(local));
    }

    /**
     * Помещается ли моб: настоящие формы блоков в настоящем мире.
     * Whether the mob fits: real block shapes in the real world.
     */
    @Override
    public boolean noCollision(Entity entity, AABB local) {
        return this.real.noCollision(entity, this.toWorld(local));
    }

    /**
     * Высота «пола» под блоком local: ступеньки и плиты - по их форме со стороны «верха» моба.
     * Height of the "floor" under the block local: stairs and slabs - by their shape on the side of the mob's "up".
     */
    public double floorLevel(BlockPos local) {
        BlockPos below = local.below();
        BlockPos world = this.toWorld(below);
        VoxelShape shape = this.real.getBlockState(world).getCollisionShape(this.real, world);
        if (shape.isEmpty()) {
            return below.getY();
        }
        Direction.Axis axis = this.up.getAxis();
        return below.getY() + (this.up.getAxisDirection() == Direction.AxisDirection.POSITIVE ? shape.max(axis) : 1.0 - shape.min(axis));
    }
}
