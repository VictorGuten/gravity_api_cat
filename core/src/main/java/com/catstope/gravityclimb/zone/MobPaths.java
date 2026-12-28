package com.catstope.gravityclimb.zone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 25.12: пути мобов по стене и потолку. На время поиска моб и мир подставляются повёрнутыми (TurnedRegion), ванильный поиск
 * работает как на обычном полу, а готовые точки поворачиваются обратно в мир.
 * Mob paths on walls and ceilings. During the search the mob and the world are substituted with turned ones (TurnedRegion),
 * the vanilla search works as on an ordinary floor, and the resulting points are turned back to the world.
 */
public final class MobPaths {
    private MobPaths() {}

    /**
     * Как далеко искать «пол» под точкой, куда моб собрался.
     * How far to look for the "floor" under the point the mob is heading to.
     */
    private static final int DROP = 32;

    /**
     * Путь помнит, для какого «верха» он найден (реализует PathMixin).
     * A path remembers for what "up" it was found (implemented by PathMixin).
     */
    public interface Turned {
        void gravityClimb$setUp(Direction up);
    }

    /**
     * Искать путь в повёрнутой картинке. vanilla - ванильный поиск (мир, цели).
     * Search for a path in the turned picture. vanilla - the vanilla search (world, targets).
     */
    public static Path find(Mob mob, Direction up, PathNavigationRegion real, Set<BlockPos> targets,
                            BiFunction<PathNavigationRegion, Set<BlockPos>, Path> vanilla) {
        BlockPos origin = BlockPos.containing(mob.position().add(GravityField.vec(up).scale(0.1)));
        TurnedRegion turned = new TurnedRegion(mob.level(), real, up, origin);
        Set<BlockPos> localTargets = new HashSet<>();
        targets.forEach(t -> localTargets.add(turned.toLocal(t)));

        GravityField.Holder holder = (GravityField.Holder) mob;
        Vec3 pos = mob.position();
        BlockPos block = mob.blockPosition();
        AABB box = mob.getBoundingBox();
        Vec3 localPos = turned.toLocal(pos);
        Path found;
        holder.gravityClimb$standIn(localPos, BlockPos.containing(localPos.x, localPos.y + 1.0E-4, localPos.z), turned.toLocal(box));
        try {
            found = vanilla.apply(turned, localTargets);
        } finally {
            holder.gravityClimb$standIn(pos, block, box);
        }
        if (found == null) {
            return null;
        }
        List<Node> nodes = new ArrayList<>(found.getNodeCount());
        for (int i = 0; i < found.getNodeCount(); i++) {
            Node n = found.getNode(i);
            BlockPos w = turned.toWorld(n.asBlockPos());
            nodes.add(n.cloneAndMove(w.getX(), w.getY(), w.getZ()));
        }
        Path path = new Path(nodes, turned.toWorld(found.getTarget()), found.canReach());
        ((Turned) (Object) path).gravityClimb$setUp(up);
        return path;
    }

    /**
     * Где должны быть ноги моба шириной width в точке пути node.
     * Where the feet of a mob of the given width must be at the path point node.
     */
    public static Vec3 feetAt(Direction up, BlockPos node, double width) {
        // ваниль: широкий моб стоит на стыке блоков
        // vanilla: a wide mob stands at the joint of blocks
        double side = (int) (width + 1.0) * 0.5 - 0.5;
        return Vec3.atCenterOf(node).add(VehicleGravity.turn(up, new Vec3(side, -0.5, side)));
    }

    /**
     * Опустить цель на «пол» моба (ваниль опускает её на пол мира); из сплошного блока - поднять.
     * Lower the target to the mob's "floor" (vanilla lowers it to the floor of the world); raise it out of a solid block.
     */
    public static BlockPos onFloor(Level level, Direction up, BlockPos target) {
        BlockPos.MutableBlockPos p = target.mutable();
        if (level.getBlockState(p).isAir()) {
            for (int i = 0; i < DROP && level.isLoaded(p); i++) {
                p.move(up.getOpposite());
                if (!level.getBlockState(p).isAir()) {
                    return p.relative(up).immutable();
                }
            }
            return target;
        }
        for (int i = 0; i < DROP && level.isLoaded(p); i++) {
            if (!level.getBlockState(p).isSolid()) {
                return p.immutable();
            }
            p.move(up);
        }
        return target;
    }

    /**
     * Можно ли туда идти гулять: под точкой со стороны гравитации есть «пол».
     * Whether the mob may stroll there: there is a "floor" under the point on the gravity side.
     */
    public static boolean hasFloor(Level level, Direction up, BlockPos target) {
        BlockPos below = onFloor(level, up, target).relative(up.getOpposite());
        BlockState state = level.getBlockState(below);
        return state.isSolidRender(level, below);
    }
}
