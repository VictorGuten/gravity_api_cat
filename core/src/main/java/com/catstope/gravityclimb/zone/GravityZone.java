package com.catstope.gravityclimb.zone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Зона гравитации: область мира, внутри которой всех тянет в direction с силой strength (1 - обычная).
 * priority - чем больше, тем главнее при пересечении зон; при равном главнее меньшая по объёму.
 *
 * A gravity zone: inside this box players, items, projectiles and falling blocks are pulled towards direction with this strength. Higher priority wins where
 * zones overlap; with equal priority the smaller zone wins.
 */
public record GravityZone(String name, AABB box, Direction direction, double strength, int priority) {

    /**
     * Зона из двух углов-блоков (оба блока входят целиком, порядок углов любой).
     * A zone from two corner blocks (both blocks are included completely, any order of corners).
     */
    public static GravityZone ofBlocks(String name, BlockPos a, BlockPos b, Direction direction, double strength, int priority) {
        AABB box = new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1.0, Math.max(a.getY(), b.getY()) + 1.0, Math.max(a.getZ(), b.getZ()) + 1.0);
        return new GravityZone(name, box, direction, strength, priority);
    }

    public GravityZone withDirection(Direction d) {
        return new GravityZone(name, box, d, strength, priority);
    }

    public GravityZone withStrength(double value) {
        return new GravityZone(name, box, direction, value, priority);
    }

    public GravityZone withPriority(int value) {
        return new GravityZone(name, box, direction, strength, value);
    }

    /**
     * Внутри ли точка; margin - запас наружу (для выхода из зоны, чтобы на границе не дёргало).
     * Whether the point is inside; margin - outward allowance (for leaving the zone, so that it does not twitch at the
     * border).
     */
    public boolean contains(Vec3 p, double margin) {
        return box.inflate(margin).contains(p);
    }

    /**
     * Главнее ли эта зона, чем other.
     * Whether this zone wins over other.
     */
    boolean beats(GravityZone other) {
        return priority != other.priority ? priority > other.priority : volume() < other.volume() - 1.0E-6;
    }

    private double volume() {
        return box.getXsize() * box.getYsize() * box.getZsize();
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("Name", name);
        t.putDouble("X0", box.minX);
        t.putDouble("Y0", box.minY);
        t.putDouble("Z0", box.minZ);
        t.putDouble("X1", box.maxX);
        t.putDouble("Y1", box.maxY);
        t.putDouble("Z1", box.maxZ);
        t.putByte("Direction", (byte) direction.get3DDataValue());
        t.putDouble("Strength", strength);
        t.putInt("Priority", priority);
        return t;
    }

    static GravityZone load(CompoundTag t) {
        return new GravityZone(t.getString("Name"), new AABB(t.getDouble("X0"), t.getDouble("Y0"), t.getDouble("Z0"),
                t.getDouble("X1"), t.getDouble("Y1"), t.getDouble("Z1")),
                Direction.from3DDataValue(t.getByte("Direction")), t.getDouble("Strength"), t.getInt("Priority"));
    }

    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeUtf(name);
        buf.writeDouble(box.minX);
        buf.writeDouble(box.minY);
        buf.writeDouble(box.minZ);
        buf.writeDouble(box.maxX);
        buf.writeDouble(box.maxY);
        buf.writeDouble(box.maxZ);
        buf.writeByte(direction.get3DDataValue());
        buf.writeDouble(strength);
        buf.writeVarInt(priority);
    }

    public static GravityZone read(RegistryFriendlyByteBuf buf) {
        return new GravityZone(buf.readUtf(), new AABB(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()),
                Direction.from3DDataValue(buf.readByte()), buf.readDouble(), buf.readVarInt());
    }
}
