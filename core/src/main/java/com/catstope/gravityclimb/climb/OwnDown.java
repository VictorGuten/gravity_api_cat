package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.Settings;
import com.catstope.gravityclimb.network.ClimbNetwork;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Ванильные предметы и правила, которые считают «низом» Y мира, - по СВОЕМУ низу игрока (22.12):
 * рывок трезубца (Тягун), плод хоруса, дождь над головой, урон от падения при другой силе гравитации.
 * Vanilla items and rules that take the world's Y for "down" - along the player's OWN down: the Riptide trident dash, chorus
 * fruit, rain overhead, fall damage with another gravity strength.
 */
public final class OwnDown {
    private OwnDown() {}

    /**
     * Дальше стольких блоков плод хоруса опору под точкой не ищет (вбок мир бесконечный).
     * The chorus fruit does not look for support under the point farther than this many blocks (sideways the world is
     * endless).
     */
    private static final int CHORUS_FALL = 64;

    /**
     * «Верх» игрока: ось хитбокса, пока он стоит на стене/потолке, или «верх» своей гравитации. Null - обычный.
     * The player's "up": the hitbox axis while he stands on a wall or ceiling, or the "up" of his gravity. Null - ordinary.
     */
    public static Direction up(Player p) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.active()) {
            return null;
        }
        Direction up = s.attached ? s.boxAxis : s.gravity.getOpposite();
        return up == Direction.UP ? null : up;
    }

    // ------------------------------------------------------------------------------------------
    // трезубец с Тягуном
    // Riptide trident

    /**
     * Направление рывка: настоящий взгляд игрока. Ваниль считает его по углам yaw/pitch, а у нас они внутри рамки.
     * Заодно отпустить поверхность: прилипание съедало рывок и прижимало игрока к блоку.
     * Direction of the dash: the player's real look. Vanilla computes it from the yaw/pitch angles, and ours are inside the
     * frame. The surface is released as well: sticking ate up the dash and pressed the player to the block.
     */
    public static Vec3 riptide(Player p, Vec3 vanilla) {
        Vec3 look = ClimbLogic.viewVector(p, p.getXRot(), p.getYRot());
        ClimbState s = ClimbLogic.state(p);
        if (s.active() && s.attached) {
            if (s.carrier != null) {
                s.detachTicks = Settings.detachWatchTicks();
                s.detachNormal = s.surfaceNormal;
                s.detachPower = vanilla.length();
                s.carrier.releasePlayer(p);
            }
            s.jumpCooldown = Settings.jumpCooldown();
            s.attached = false;
            s.lockedTarget = null;
            s.lockTicks = 0;
        }
        return look == null ? vanilla : look.normalize().scale(vanilla.length());
    }

    /**
     * Рывок с земли: ваниль подбрасывает игрока на 1.2 блока вверх по миру - здесь от своего «пола».
     * (Поверхность уже отпущена, но хитбокс ещё повёрнут - «верх» берём по нему.)
     * A dash from the ground: vanilla tosses the player 1.2 blocks up in the world - here away from his "floor". (The
     * surface is already released, but the hitbox is still turned - "up" is taken from it.)
     */
    public static Vec3 riptideLift(Player p, Vec3 vanilla) {
        Direction axis = ClimbLogic.state(p).boxAxis;
        return axis == Direction.UP ? vanilla : ClimbLogic.axisVec(axis).scale(vanilla.length());
    }

    /**
     * Идёт ли дождь на повёрнутого игрока: по середине тела, а не по точке ног (на стене она лежит внутри блока).
     * Whether rain falls on a turned player: by the middle of the body, not by the feet point (on a wall it lies inside a
     * block).
     */
    public static boolean inRain(Player p) {
        AABB b = p.getBoundingBox();
        Vec3 c = b.getCenter();
        return p.level().isRainingAt(BlockPos.containing(c)) || p.level().isRainingAt(BlockPos.containing(c.x, b.maxY, c.z));
    }

    // ------------------------------------------------------------------------------------------
    // плод хоруса
    // chorus fruit

    /**
     * Ванильный randomTeleport, но «вниз» - к своему полу: от случайной точки спускаемся по up до первой опоры и ставим
     * игрока на неё. Возвращает true, если переместили; false - места нет (ваниль попробует другую точку).
     * Vanilla randomTeleport, but "down" is towards the player's own floor: from a random point we go down against up to the
     * first support and put the player on it. Returns true if moved; false - no room (vanilla will try another point).
     */
    public static boolean teleportToOwnFloor(ServerPlayer p, Direction up, double x, double y, double z) {
        Level level = p.level();
        Direction down = up.getOpposite();
        BlockPos pos = BlockPos.containing(x, y, z);
        int steps = 0;
        while (true) {
            BlockPos below = pos.relative(down);
            if (steps++ > CHORUS_FALL || level.isOutsideBuildHeight(below) || !level.hasChunkAt(below)) {
                return false;
            }
            if (level.getBlockState(below).blocksMotion()) {
                break;
            }
            pos = below;
        }
        // точка на грани между pos и опорой: вдоль «верха» - по грани, поперёк - как выпало
        // the point on the face between pos and the support: along "up" - on the face, across - as it fell out
        Vec3 face = Vec3.atCenterOf(pos).subtract(ClimbLogic.axisVec(up).scale(0.5));
        Vec3 feet = new Vec3(up.getAxis() == Direction.Axis.X ? face.x : x, up.getAxis() == Direction.Axis.Y ? face.y : y,
                up.getAxis() == Direction.Axis.Z ? face.z : z);
        AABB box = ClimbLogic.orientedBox(feet, up, p.getBbWidth(), p.getBbHeight());
        if (!level.noCollision(p, box.deflate(1.0E-6)) || level.containsAnyLiquid(box)) {
            return false;
        }
        // опора бывает ниже грани блока (полублок, снег) - опуститься на неё
        // the support may be lower than the block's face (a slab, snow) - go down onto it
        Vec3 drop = Entity.collideBoundingBox(p, ClimbLogic.axisVec(down), box, level, List.of());
        if (drop.length() < 0.999) {
            feet = feet.add(drop);
        }
        p.teleportTo(feet.x, feet.y, feet.z);
        level.broadcastEntityEvent(p, (byte) 46); // частицы телепорта, как в ванилле / teleport particles, as in vanilla
        // ухватиться за новую опору с запасом
        // grab the new support with a larger reach
        PacketDistributor.sendToPlayer(p, new ClimbNetwork.GrabS2C(10));
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // урон от падения
    // fall damage

    /**
     * Ванильная тяжесть и затухание скорости падения за тик.
     * Vanilla gravity and damping of the fall speed per tick.
     */
    private static final double GRAVITY = 0.08, DRAG = 0.98;

    /**
     * С какой высоты в ванилле набирается та же скорость удара, что при падении с distance при силе гравитации strength.
     * Урон ваниль считает по этой высоте. При силе 1 - сама distance. Считаем по высоте, а не меряем в полёте,
     * чтобы урон не зависел от лагов.
     * From what height in vanilla the same impact speed is reached as when falling from distance with the gravity strength
     * strength. Vanilla computes the damage by this height. With strength 1 it is distance itself. Computed from the height,
     * not measured in flight, so that damage does not depend on lag.
     */
    public static double vanillaFallHeight(double distance, double strength) {
        if (Math.abs(strength - 1.0) < 1.0E-6 || distance <= 0.0) {
            return distance;
        }
        if (strength <= 0.0) {
            return 0.0; // невесомость: падения нет / weightlessness: no fall
        }
        double hit = impactSpeed(distance, GRAVITY * strength);
        double fallen = 0.0, v = 0.0;
        while (true) {
            double next = (v + GRAVITY) * DRAG;
            if (next >= hit) {
                return fallen + next * (hit - v) / (next - v);
            }
            if (next - v < 1.0E-6) {
                return distance * strength; // быстрее, чем в ванилле вообще можно упасть / faster than it is possible to fall in vanilla at all
            }
            v = next;
            fallen += v;
        }
    }

    /**
     * Скорость (блоков за тик) после падения с высоты distance при тяжести g; между тиками - плавно.
     * Speed (blocks per tick) after falling from the height distance with gravity g; smooth between ticks.
     */
    private static double impactSpeed(double distance, double g) {
        double fallen = 0.0, v = 0.0;
        while (true) {
            double next = (v + g) * DRAG;
            if (fallen + next >= distance) {
                return v + (next - v) * (distance - fallen) / next;
            }
            if (next - v < 1.0E-7) {
                return next; // скорость больше не растёт - держит воздух / the speed no longer grows - held by the air
            }
            v = next;
            fallen += v;
        }
    }
}
