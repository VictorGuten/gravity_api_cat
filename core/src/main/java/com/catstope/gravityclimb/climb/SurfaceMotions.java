package com.catstope.gravityclimb.climb;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 20.12: блоки, которые сами двигают прилипшего к ним игрока (ленты конвейера и т.п.), на любой их грани.
 * Ядро про конкретные моды не знает: аддоны (и другие моды) регистрируют здесь своего «поставщика».
 * Каждый тик, пока игрок прилип к обычному блоку (не к движущейся постройке), ядро спрашивает поставщиков,
 * как этот блок движет игрока на этой грани, и сдвигает игрока вдоль поверхности (ClimbLogic.rideSurface).
 * Blocks that move a player attached to them by themselves (conveyor belts and the like), on any of their faces. The core
 * knows nothing about particular mods: addons (and other mods) register their "provider" here. Every tick while the player
 * is attached to a normal block (not to a moving structure), the core asks the providers how this block moves the player on
 * this face, and shifts him along the surface (ClimbLogic.rideSurface).
 */
public final class SurfaceMotions {
    private SurfaceMotions() {}

    /**
     * Поставщик движения. pos и state - блок, к грани которого прилип игрок; normal - нормаль этой грани
     * (от блока к игроку, в мире). Вернуть сдвиг за тик в мире или null, если этот блок не свой или стоит.
     * Motion provider. pos and state - the block whose face the player is attached to; normal - the normal of this face
     * (from the block to the player, in the world). Return the shift per tick in the world, or null if the block is not
     * yours or stands still.
     */
    @FunctionalInterface
    public interface Provider {
        Vec3 motion(Player player, BlockPos pos, BlockState state, Vec3 normal);

        /**
         * 20.12: настоящая нормаль поверхности блока на стороне игрока, если коллизия блока её искажает
         * (наклонная лента сделана ступеньками: найденная нормаль скачет между верхом и углом ступенек).
         * null - брать найденную (по умолчанию).
         * The true normal of the block's surface on the player's side, if the block's collision distorts it (a sloped belt
         * is made of steps: the found normal jumps between the top and the corner of the steps). null - use the found one
         * (default).
         */
        default Vec3 surfaceNormal(Player player, BlockPos pos, BlockState state, Vec3 found) {
            return null;
        }

        /**
         * 26.12: ось, вокруг которой крутится этот блок (лента - как колесо), единичный вектор; null - блок не свой. С Shift игрок
         * может перекатиться через край поперёк этой оси (торец ленты), а вдоль неё (боковина) его держит. Стоящая лента - тоже.
         * The axis this block runs around (a belt is like a wheel), a unit vector; null - the block is not yours. With Shift the
         * player may roll over an edge across this axis (the end of a belt), while along it (a side) he is held. A stopped belt too.
         */
        default Vec3 rollAxis(Player player, BlockPos pos, BlockState state) {
            return null;
        }
    }

    private static final List<Provider> PROVIDERS = new CopyOnWriteArrayList<>();

    /**
     * Зарегистрировать поставщика (вызывать при загрузке мода).
     * Register a provider (call while the mod is loading).
     */
    public static void register(Provider provider) {
        PROVIDERS.add(provider);
    }

    /**
     * Есть ли хоть один поставщик (иначе блок под игроком даже не смотрим).
     * Whether there is at least one provider (otherwise the block under the player is not even looked at).
     */
    public static boolean any() {
        return !PROVIDERS.isEmpty();
    }

    /**
     * Настоящая нормаль от поставщиков для этого блока или null (см. Provider.surfaceNormal).
     * The true normal from the providers for this block, or null (see Provider.surfaceNormal).
     */
    static Vec3 surfaceNormalAt(Player player, BlockPos pos, BlockState state, Vec3 found) {
        for (Provider provider : PROVIDERS) {
            Vec3 n = provider.surfaceNormal(player, pos, state, found);
            if (n != null) {
                return n;
            }
        }
        return null;
    }

    /**
     * Ось вращения блока от поставщиков или null (см. Provider.rollAxis).
     * The block's axis from the providers, or null (see Provider.rollAxis).
     */
    public static Vec3 rollAxisAt(Player player, BlockPos pos, BlockState state) {
        for (Provider provider : PROVIDERS) {
            Vec3 axis = provider.rollAxis(player, pos, state);
            if (axis != null) {
                return axis;
            }
        }
        return null;
    }

    /**
     * Первый ответ поставщиков для этого блока или null.
     * The first answer of the providers for this block, or null.
     */
    public static Vec3 motionAt(Player player, BlockPos pos, BlockState state, Vec3 normal) {
        for (Provider provider : PROVIDERS) {
            Vec3 m = provider.motion(player, pos, state, normal);
            if (m != null) {
                return m;
            }
        }
        return null;
    }
}
