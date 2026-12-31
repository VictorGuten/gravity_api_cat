package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.Config;
import com.catstope.gravityclimb.Settings;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Вся логика хождения по стенам и потолку. Собственная реализация (идея как у Nyf's Spiders,
 * код не копировался).
 *
 * Каждый тик на клиенте-владельце (tickLocal):
 *  1) probe - найти ближайшие коллизии вокруг «кубика у ног». Нормаль поверхности = направление
 *     от ближайшей точки к центру кубика. На ровной поверхности она точная, на внешнем ребре плавно
 *     поворачивается, пока игрок его огибает (получается дуга). На внутреннем углу игрок переходит
 *     на стену, в которую упирается.
 *  2) поворот хитбокса на 90 градусов к новой поверхности, если для него есть место;
 *  3) rotateFrameToward - рамка (камера и модель) поворачивается к нормали на ограниченный угол за тик;
 *  4) tryTravel (вызывается из LivingEntity.travel) - движение: ввод берётся в локальной рамке,
 *     проецируется на поверхность, вместо гравитации действует «прилипание» вдоль -нормали.
 *
 * All the logic of walking on walls and ceilings. Our own implementation (the idea is like in Nyf's Spiders, the code was
 * not copied).
 *
 * Every tick on the owning client (tickLocal):
 *  1) probe - find the nearest collisions around the "foot cube". The surface normal is the direction from the nearest point
 * to the centre of the cube. On a flat surface it is exact, on an outer edge it turns smoothly while the player goes around
 * it (an arc comes out). In an inner corner the player moves onto the wall he pushes into.
 *  2) turning the hitbox by 90 degrees to the new surface if there is room for it;
 *  3) rotateFrameToward - the frame (camera and model) turns to the normal by a limited angle per tick;
 *  4) tryTravel (called from LivingEntity.travel) - movement: the input is taken in the local frame and projected onto the
 * surface, and instead of gravity "sticking" along -normal works.
 */
public final class ClimbLogic {
    private ClimbLogic() {}

    private static final float DEG = Mth.DEG_TO_RAD;

    // ------------------------------------------------------------------------------------------
    // доступ к состоянию
    // state access

    /**
     * Получить данные лазания игрока.
     * Get the player's climbing data.
     */
    public static ClimbState state(Player player) {
        return ((ClimberAccess) player).gravityApiCat$getClimbState();
    }

    // ------------------------------------------------------------------------------------------
    // хитбокс: полный размер игрока, положенный вдоль нормали поверхности
    //
    // Хитбоксы Minecraft всегда ровные по осям мира, поэтому коробка поворачивается шагами по 90 градусов («ось хитбокса»).
    // Позиция сущности остаётся точкой ног (центр грани, стоящей на поверхности), как в ванилле. «Кубик у ног» (ширина x
    // ширина x ширина со стороны ног) - та часть, которая касается поверхности; коробка всегда поворачивается вокруг его
    // центра («якоря»), поэтому модель и камера не прыгают.
    // hitbox: full player size, laid along the surface normal
    //
    // Minecraft hitboxes are axis-aligned, so the box turns in 90 degree steps ("box axis").
    // The entity position stays the feet point (centre of the box face on the surface), like vanilla.
    // The "foot cube" (width x width x width at the feet end) is the part that touches the surface;
    // the box always turns around its centre (the "anchor"), so the model and the camera do not jump.

    /**
     * Направление (Direction) как единичный вектор.
     * A direction (Direction) as a unit vector.
     */
    public static Vec3 axisVec(Direction d) {
        return new Vec3(d.getStepX(), d.getStepY(), d.getStepZ());
    }

    /**
     * Хитбокс, «лежащий» вдоль оси axis: грань ног - центр в точке feet, длина height вдоль оси,
     * ширина width поперёк. Для UP это ровно ванильный хитбокс.
     * A hitbox "lying" along axis: the feet face has its centre at the point feet, the length height goes along the axis,
     * the width width across. For UP it is exactly the vanilla hitbox.
     */
    public static AABB orientedBox(Vec3 feet, Direction axis, double width, double height) {
        double w = width * 0.5;
        double x0 = feet.x - w, x1 = feet.x + w, y0 = feet.y - w, y1 = feet.y + w, z0 = feet.z - w, z1 = feet.z + w;
        switch (axis) {
            case UP -> { y0 = feet.y; y1 = feet.y + height; }
            case DOWN -> { y0 = feet.y - height; y1 = feet.y; }
            case EAST -> { x0 = feet.x; x1 = feet.x + height; }
            case WEST -> { x0 = feet.x - height; x1 = feet.x; }
            case SOUTH -> { z0 = feet.z; z1 = feet.z + height; }
            case NORTH -> { z0 = feet.z - height; z1 = feet.z; }
        }
        return new AABB(x0, y0, z0, x1, y1, z1);
    }

    /**
     * Центр «кубика у ног» (width x width x width). Вокруг этой точки поворачивается хитбокс,
     * поэтому модель и камера не прыгают при повороте хитбокса.
     * Centre of the "foot cube" (width x width x width). The hitbox turns around this point, so the model and the camera do
     * not jump when it turns.
     */
    public static Vec3 anchor(Player p) {
        Direction a = state(p).boxAxis;
        double h = p.getBbWidth() * 0.5;
        return p.position().add(a.getStepX() * h, a.getStepY() * h, a.getStepZ() * h);
    }

    /**
     * То же, что anchor, но между тиками (для отрисовки).
     * The same as anchor, but between ticks (for drawing).
     */
    public static Vec3 anchorLerp(Player p, float pt) {
        Vec3 onCarrier = anchorOnCarrier(p, pt);
        if (onCarrier != null) {
            return onCarrier.add(WallJump.turnOffset(p, pt));
        }
        Direction a = state(p).boxAxis;
        double h = p.getBbWidth() * 0.5;
        return new Vec3(
                Mth.lerp(pt, p.xo, p.getX()) + a.getStepX() * h,
                Mth.lerp(pt, p.yo, p.getY()) + a.getStepY() * h,
                Mth.lerp(pt, p.zo, p.getZ()) + a.getStepZ() * h).add(WallJump.turnOffset(p, pt));
    }

    // ------------------------------------------------------------------------------------------
    // отрисовка между тиками на движущейся штуке (19.12)
    //
    // Ваниль рисует игрока между тиками на ПРЯМОЙ от прошлой позиции к новой, а штуку Create - поворачивая по ДУГЕ.
    // На быстрой мельнице (256 об/мин - ~77 градусов за тик) прямая проходит внутри круга: у кончика лопасти до
    // ~1.2 блока ближе к оси. Модель между тиками «ныряла» в лопасть, камера каждый тик дёргалась. Поэтому, пока
    // игрок прилип к такой штуке, рисуем его в координатах штуки: точка и рамка игрока на штуке плавно идут от прошлого
    // тика к текущему, а в мир переводятся по позе штуки на тот же момент кадра. Физику и сервер это не меняет.
    // drawing between ticks on a moving contraption
    //
    // Vanilla draws a player between ticks along a STRAIGHT line from the previous position to the new one, and a Create
    // contraption is drawn turning along an ARC. On a fast windmill (256 rpm is ~77 degrees per tick) the straight line
    // passes inside the circle: at the blade tip up to ~1.2 blocks closer to the axis. Between ticks the model "dived" into
    // the blade and the camera twitched every tick. So while the player is attached to such a contraption, he is drawn in
    // its coordinates: his point and frame on the contraption go smoothly from the last tick to the current one, and are
    // converted to the world by the contraption's pose at the same moment of the frame. Physics and the server are not
    // affected.

    /**
     * Штука, по позе которой рисуем игрока между тиками, или null (тогда как в ванилле).
     * The contraption by whose pose the player is drawn between ticks, or null (then as in vanilla).
     */
    private static MovingSurface renderCarrier(Player p) {
        MovingSurface c = alignedSurface(p);
        if (c == null) {
            c = DeckJump.flyingOver(p, state(p)); // 26.12: в прыжке над палубой - тоже по позе корабля / in a jump over a deck - by the ship's pose too
        }
        return c != null && c.isValid() ? c : null;
    }

    /**
     * Центр кубика у ног между тиками, посчитанный в координатах штуки (см. выше), или null.
     * Прошлая позиция - xOld/yOld/zOld (по ним ваниль рисует модель), текущая - позиция сейчас.
     * Centre of the foot cube between ticks computed in the contraption's coordinates (see above), or null. The previous
     * position is xOld/yOld/zOld (vanilla draws the model by them), the current one is the position now.
     */
    public static Vec3 anchorOnCarrier(Player p, float pt) {
        if (pt >= 1.0F) {
            return null;
        }
        MovingSurface c = renderCarrier(p);
        if (c == null) {
            return null;
        }
        Direction a = state(p).boxAxis;
        double h = p.getBbWidth() * 0.5;
        Vec3 old = new Vec3(p.xOld + a.getStepX() * h, p.yOld + a.getStepY() * h, p.zOld + a.getStepZ() * h);
        Vec3 l0 = c.toLocalAt(old, 0.0F);
        Vec3 l1 = c.toLocalAt(anchor(p), 1.0F);
        if (l0 == null || l1 == null) {
            return null;
        }
        Vec3 w = c.toWorldAt(l0.lerp(l1, pt), pt);
        if (w == null || !Double.isFinite(w.x) || !Double.isFinite(w.y) || !Double.isFinite(w.z)) {
            return null;
        }
        // защита от сбоя позы: дальше 16 блоков от ванильной точки - рисуем по-ванильному
        // protection against a broken pose: farther than 16 blocks from the vanilla point - draw the vanilla way
        Vec3 vanilla = old.lerp(anchor(p), pt);
        return w.distanceToSqr(vanilla) > 16.0 * 16.0 ? null : w;
    }

    /**
     * Насколько сдвинуть модель от места, где её поставила ваниль (прямая между тиками), чтобы она стояла на штуке,
     * или null - сдвигать не нужно.
     * How far to shift the model from the place where vanilla put it (the straight line between ticks) so that it stands on
     * the contraption, or null - no shift needed.
     */
    public static Vec3 renderOffsetOnCarrier(Player p, float pt) {
        Vec3 w = anchorOnCarrier(p, pt);
        if (w == null) {
            return null;
        }
        Direction a = state(p).boxAxis;
        double h = p.getBbWidth() * 0.5;
        Vec3 vanilla = new Vec3(
                Mth.lerp(pt, p.xOld, p.getX()) + a.getStepX() * h,
                Mth.lerp(pt, p.yOld, p.getY()) + a.getStepY() * h,
                Mth.lerp(pt, p.zOld, p.getZ()) + a.getStepZ() * h);
        return w.subtract(vanilla);
    }

    /**
     * Рамка между тиками в координатах штуки: прошлая и текущая рамки переводятся в координаты штуки
     * (каждая по своей позе), плавно смешиваются и переводятся обратно по позе штуки на момент кадра.
     * Так модель и камера поворачиваются ровно вместе с лопастью, не отставая и не обгоняя её. null - нет штуки.
     * The frame between ticks in the contraption's coordinates: the previous and the current frames are converted to its
     * coordinates (each by its own pose), blended smoothly and converted back by the contraption's pose at the moment of the
     * frame. This way the model and the camera turn exactly together with the blade, neither lagging behind nor running
     * ahead. null - no contraption.
     */
    private static Quaternionf frameOnCarrier(Player p, ClimbState s, float pt) {
        if (pt >= 1.0F) {
            return null;
        }
        MovingSurface c = renderCarrier(p);
        if (c == null) {
            return null;
        }
        Quaternionf o0 = MovingSurfaces.orientationAt(c, 0.0F);
        Quaternionf o1 = MovingSurfaces.orientationAt(c, 1.0F);
        Quaternionf ot = MovingSurfaces.orientationAt(c, pt);
        if (o0 == null || o1 == null || ot == null) {
            return null;
        }
        Quaternionf f0 = o0.conjugate(new Quaternionf()).mul(s.prevFrame).normalize();
        Quaternionf f1 = o1.conjugate(new Quaternionf()).mul(s.frame).normalize();
        Quaternionf q = ot.mul(f0.slerp(f1, pt, new Quaternionf()), new Quaternionf()).normalize();
        return Float.isFinite(q.x) && Float.isFinite(q.y) && Float.isFinite(q.z) && Float.isFinite(q.w) ? q : null;
    }

    /**
     * Рамка для отрисовки на долю тика: на штуке - в её координатах, иначе обычная плавная (slerp).
     * The frame for drawing at a tick fraction: on a contraption - in its coordinates, otherwise the ordinary smooth one
     * (slerp).
     */
    private static Quaternionf renderFrameAny(Player p, ClimbState s, float pt) {
        Quaternionf q = frameOnCarrier(p, s, pt);
        return q != null ? q : s.renderFrame(pt, new Quaternionf());
    }

    /**
     * Кубик у ног - часть хитбокса, которая касается поверхности. По нему ищутся поверхности.
     * The foot cube is the part of the hitbox that touches the surface. Surfaces are searched for by it.
     */
    public static AABB footCube(Player p) {
        Vec3 c = anchor(p);
        double h = p.getBbWidth() * 0.5;
        return new AABB(c.x - h, c.y - h, c.z - h, c.x + h, c.y + h, c.z + h);
    }

    /**
     * Поместится ли полный хитбокс, если повернуть его к оси axis вокруг кубика у ног (с допуском для захвата).
     * Whether the full hitbox fits if it is turned to axis around the foot cube (with the grabbing tolerance).
     */
    public static boolean boxFits(Player p, Direction axis) {
        return boxFits(p, axis, true);
    }

    /**
     * Поместится ли полный хитбокс, если повернуть его к оси axis вокруг кубика у ног.
     * grabbing = true - игрок цепляется за поверхность: блоки движущихся структур мешают повороту, только если
     * хитбокс влезает в них заметно (четверть ширины). У прыгнувшего на штуку игрока хитбокс на мгновение чуть
     * входит в её блоки (штука выталкивает его уже после нашего тика), и точная проверка не давала ему прицепиться.
     * grabbing = false - игрок отцепился (прыжок, падение): допуск маленький. Иначе выпрямленный хитбокс рядом с
     * наклонённым бортом корабля заходил в корабль (тем глубже, чем выше хитбокс), Sable выталкивал игрока
     * из своих блоков - и игрока «выстреливало» от борта. Теперь хитбокс остаётся повёрнутым, пока не отлетит.
     *
     * Whether the full hitbox fits if it is turned to axis around the foot cube. grabbing = true - the player is grabbing a
     * surface: blocks of moving structures prevent the turn only if the hitbox gets into them noticeably (a quarter of the
     * width). When a player jumps onto a contraption, the hitbox enters its blocks slightly for a moment (the contraption
     * pushes him out only after our tick), and an exact check did not let him attach. grabbing = false - the player has
     * detached (a jump, a fall): the tolerance is small. Otherwise the straightened hitbox near a tilted ship side went into
     * the ship (the taller the hitbox, the deeper), Sable pushed the player out of its blocks - and he was "launched" off
     * the side. Now the hitbox stays turned until the player has flown away.
     */
    public static boolean boxFits(Player p, Direction axis, boolean grabbing) {
        double w = p.getBbWidth();
        Vec3 feet = anchor(p).subtract(axisVec(axis).scale(w * 0.5));
        AABB box = orientedBox(feet, axis, w, p.getBbHeight()).deflate(1.0E-7);
        double tolerance = w * (grabbing ? 0.25 : Settings.detachBoxTolerance());
        // с постройкой, к которой прилип, игрок сталкивается повёрнутым хитбоксом (alignedBox), а он от поворота
        // мирового хитбокса не зависит: её блоки повороту мирового не мешают
        // with the structure he is attached to the player collides by the turned hitbox (alignedBox), and that one does not
        // depend on the turn of the world hitbox: its blocks do not prevent turning the world one
        MovingSurface skip = grabbing ? alignedSurface(p) : null;
        // 20.12 (шаг 2): блоки мира - без заменённых «виртуальной» поверхностью (ступеньки наклонной ленты)
        // world blocks - without those replaced by a "virtual" surface (the steps of a sloped belt)
        return MovingSurfaces.noWorldCollision(p, box) && !MovingSurfaces.intersectsAny(p, box.deflate(tolerance), true, null, skip);
    }

    // ------------------------------------------------------------------------------------------
    // повёрнутый хитбокс на движущихся постройках (0.6.0)
    //
    // Мировой хитбокс всегда осевой (поворачивается только на 90 градусов). На наклонённой постройке (штука Create)
    // он касался палубы углом: модель висела в воздухе (это прикрывал surfaceDrop), у наклонённых бортов упирался
    // раньше времени. Теперь с блоками той постройки, к которой игрок прилип, он сталкивается другой коробкой -
    // осевой в ЛОКАЛЬНЫХ координатах постройки (там её блоки стоят ровно). Значит, относительно палубы/стены она
    // ровная и поворачивается вместе с постройкой плавно, на любой угол. Устроена как мировой хитбокс: кубик у ног
    // (центр - anchor) и вытянутая от него вдоль оси alignedAxis часть до полной высоты игрока.
    // Ось - ближайшая ЛОКАЛЬНАЯ ось постройки к «верху» поверхности; меняется, только если новой коробке хватает места.
    // С блоками мира и с другими постройками игрок по-прежнему сталкивается мировым хитбоксом.
    // the turned hitbox on moving structures
    //
    // The world hitbox is always axis-aligned (turns only by 90 degrees). On a tilted structure (a Create contraption) it
    // touched the deck with a corner: the model hung in the air (surfaceDrop covered this up), and at tilted sides it ran
    // into them too early. Now with the blocks of the structure he is attached to the player collides by another box -
    // axis-aligned in the structure's LOCAL coordinates (its blocks stand straight there). So it is straight relative to the
    // deck or wall and turns together with the structure smoothly, by any angle. It is built like the world hitbox: the foot
    // cube (centre - anchor) and the part stretched from it along alignedAxis to the player's full height. The axis is the
    // structure's LOCAL axis closest to the surface's "up"; it changes only if there is room for the new box. With world
    // blocks and other structures the player still collides by the world hitbox.

    /**
     * Повёрнутый хитбокс: постройка, ось в её координатах и сама коробка в её координатах.
     * The turned hitbox: the structure, the axis in its coordinates and the box itself in its coordinates.
     */
    public record AlignedBox(MovingSurface surface, Direction axis, AABB local) {}

    /**
     * Постройка, с блоками которой игрок сейчас сталкивается повёрнутым хитбоксом, или null.
     * Свой игрок (клиент) - пока прилип к постройке, которая это умеет (MovingSurface.alignsHitbox).
     * Чужой игрок на клиенте - по присланной постройке (только для отрисовки: модель ставится на палубу).
     * На сервере - null (сервер столкновения игрока не считает).
     * The structure with whose blocks the player now collides by the turned hitbox, or null. The local player (client) -
     * while attached to a structure that can do this (MovingSurface.alignsHitbox). Another player on the client - by the
     * structure sent (only for drawing: the model is put on the deck). On the server - null (the server does not compute the
     * player's collisions).
     */
    public static MovingSurface alignedSurface(Player p) {
        if (!p.level().isClientSide || !MovingSurfaces.any()) {
            return null;
        }
        ClimbState s = state(p);
        if (!s.active()) {
            return null;
        }
        if (p.isLocalPlayer()) {
            MovingSurface c = s.carrier;
            return c != null && s.attached && s.alignedAxis != null && c.equals(s.alignedFor) && turnsHitbox(s, c)
                    && physicsActive(p, s) ? c : null;
        }
        if (s.netCarrierKey == null) {
            return null;
        }
        MovingSurface c = MovingSurfaces.resolve(p.level(), s.netCarrierKey);
        return c != null && turnsHitbox(s, c) ? c : null;
    }

    /**
     * 26.12: работает ли на постройке c повёрнутый хитбокс для этого игрока. Штука Create - всегда. Постройка, с которой
     * игрока сталкивает её собственный мод (корабль Sable), - только при /climb: там игрока двигает наш шаг
     * (travelOnCarrier), он не заходит в ванильное движение, и столкновения Sable не вмешиваются. При своей гравитации без
     * /climb игрок ходит ванильным движением, его сталкивает Sable обычным хитбоксом - вторая коробка только спорила бы.
     * Whether the turned hitbox works on the structure c for this player. A Create contraption - always. A structure whose
     * own mod collides the player with it (a Sable ship) - only with /climb: there our step moves the player
     * (travelOnCarrier), it does not enter vanilla movement, and Sable's collisions do not interfere. With own gravity
     * without /climb the player walks by vanilla movement and Sable collides him by the ordinary hitbox - a second box would
     * only argue with it.
     */
    static boolean turnsHitbox(ClimbState s, MovingSurface c) {
        return c.alignsHitbox() && (s.enabled || !c.collidesNatively());
    }

    /**
     * Коробка игрока в координатах постройки c с осью axis (в её координатах): кубик у ног вокруг anchor
     * и продолжение вдоль оси до полной высоты.
     * The player's box in the coordinates of the structure c with axis (in its coordinates): the foot cube around anchor and
     * its continuation along the axis to the full height.
     */
    public static AABB alignedLocalBox(Player p, MovingSurface c, Direction axis) {
        double w = p.getBbWidth();
        Vec3 feet = c.toLocal(anchor(p)).subtract(axisVec(axis).scale(w * 0.5));
        return orientedBox(feet, axis, w, p.getBbHeight());
    }

    /**
     * Повёрнутый хитбокс своего игрока для постройки owner (её объект, MovingSurface.owner) или null,
     * если с ней игрок сталкивается обычным хитбоксом. Для миксинов совместимости (столкновения Create).
     * The local player's turned hitbox for the structure owner (its object, MovingSurface.owner), or null if the player
     * collides with it by the ordinary hitbox. For compatibility mixins (Create collisions).
     */
    public static AlignedBox alignedBoxFor(Player p, Object owner) {
        if (!p.isLocalPlayer()) {
            return null;
        }
        MovingSurface c = alignedSurface(p);
        if (c == null || c.owner() != owner) {
            return null;
        }
        Direction axis = state(p).alignedAxis;
        return new AlignedBox(c, axis, alignedLocalBox(p, c, axis));
    }

    /**
     * 19.12 (стык двух штук): повёрнутый хитбокс своего игрока для ДРУГОЙ постройки owner - коробка, ровная
     * относительно постройки, к которой он прилип (её и вернём в AlignedBox.surface), или null.
     * Миксин совместимости переводит её в координаты owner, чтобы соседняя штука сталкивала игрока той же коробкой.
     * Joint of two contraptions: the local player's turned hitbox for ANOTHER structure owner - a box straight relative to
     * the structure he is attached to (it is returned in AlignedBox.surface), or null. The compatibility mixin converts it
     * to the coordinates of owner, so that the neighbouring contraption collides the player by the same box.
     */
    public static AlignedBox alignedBoxOnOther(Player p, Object owner) {
        if (!p.isLocalPlayer()) {
            return null;
        }
        MovingSurface c = alignedSurface(p);
        if (c == null || c.owner() == owner || !c.isValid()) {
            return null;
        }
        Direction axis = state(p).alignedAxis;
        return new AlignedBox(c, axis, alignedLocalBox(p, c, axis));
    }

    /**
     * 21.12: настоящий (повёрнутый, «оранжевый») хитбокс игрока для попаданий и отрисовки - одинаково на любой стороне.
     * Свой игрок - по своему состоянию; чужой на клиенте и любой на сервере - по присланным штуке, точке и оси, от
     * СВОЕЙ копии штуки: на быстрой мельнице коробка не отстаёт от лопасти. null - игрок не на штуке: работает обычный.
     * The player's real (turned, "orange") hitbox for hits and drawing - the same on either side. The local player - by his
     * own state; another one on the client and anyone on the server - by the contraption, point and axis sent, from the
     * side's OWN copy of the contraption: on a fast windmill the box does not lag behind the blade. null - the player is not
     * on a contraption: the ordinary one works.
     */
    public static AlignedBox realBox(net.minecraft.world.entity.Entity e) {
        if (!(e instanceof Player p) || !MovingSurfaces.any()) {
            return null;
        }
        if (p.level().isClientSide && p.isLocalPlayer()) {
            MovingSurface c = alignedSurface(p);
            return c == null ? null : new AlignedBox(c, state(p).alignedAxis, alignedLocalBox(p, c, state(p).alignedAxis));
        }
        ClimbState s = state(p);
        if (s.netCarrierKey == null || !s.active() || !s.attached || p.isSpectator()) {
            return null;
        }
        MovingSurface c = MovingSurfaces.resolve(p.level(), s.netCarrierKey);
        if (c == null || !turnsHitbox(s, c) || !c.isValid()) {
            return null;
        }
        if (c.toWorld(s.netCarrierLocal).distanceToSqr(p.position()) > 16.0 * 16.0) {
            // данные клиента не сходятся с тем, где игрок на сервере: не верим, работает обычный хитбокс
            // the client's data does not agree with where the player is on the server: not trusted, the ordinary hitbox
            // works
            return null;
        }
        double w = p.getBbWidth();
        Vec3 feet = s.netCarrierLocal.subtract(axisVec(s.netCarrierAxis).scale(w * 0.5));
        return new AlignedBox(c, s.netCarrierAxis, orientedBox(feet, s.netCarrierAxis, w, p.getBbHeight()));
    }

    /**
     * 21.12: где отрезок from-to (в мире) входит в повёрнутый хитбокс, раздутый на inflate; изнутри - сама точка from.
     * Where the segment from-to (in the world) enters the turned hitbox inflated by inflate; from inside - the point from
     * itself.
     */
    public static Vec3 clipRealBox(AlignedBox box, Vec3 from, Vec3 to, double inflate) {
        Vec3 a = box.surface().toLocal(from), b = box.surface().toLocal(to);
        AABB bb = box.local().inflate(inflate);
        return bb.contains(a) ? from : bb.clip(a, b).map(box.surface()::toWorld).orElse(null);
    }

    /**
     * 21.12: задевает ли ровная по миру коробка area повёрнутый хитбокс (зона удара моба).
     * Whether the world-straight box area touches the turned hitbox (a mob's attack area).
     */
    public static boolean realBoxTouches(AlignedBox box, AABB area) {
        Vec3[] axes = alignedAxesWorld(box.surface());
        AABB l = box.local();
        return axes != null && MovingSurfaces.obbIntersectsAabb(box.surface().toWorld(l.getCenter()), axes,
                new double[] {l.getXsize() * 0.5, l.getYsize() * 0.5, l.getZsize() * 0.5}, area);
    }

    /**
     * 21.12: дополнить ванильный поиск «кого задел луч» игроками на штуках: их обычный хитбокс из поиска исключён
     * (SkipAligned), здесь проверяем повёрнутый. Возвращает ближайшее попадание: vanilla или наше.
     * maxSqr - предел расстояния в квадрате; inflate - запас вокруг хитбокса (как у ванили для этого луча).
     * Add players on contraptions to the vanilla search "whom the ray touched": their ordinary hitbox is excluded from the
     * search (SkipAligned), and here the turned one is checked. Returns the nearest hit: vanilla or ours. maxSqr - the
     * distance limit squared; inflate - the allowance around the hitbox (as vanilla has for this ray).
     */
    public static net.minecraft.world.phys.EntityHitResult hitRealBoxes(net.minecraft.world.phys.EntityHitResult vanilla, Level level,
            net.minecraft.world.entity.Entity shooter, Vec3 from, Vec3 to, SkipAligned filter, double maxSqr, float inflate) {
        double best = maxSqr;
        if (vanilla != null) {
            net.minecraft.world.entity.Entity e = vanilla.getEntity();
            AABB bb = e.getBoundingBox().inflate(inflate < 0.0F ? e.getPickRadius() : inflate);
            best = Math.min(best, bb.contains(from) ? 0.0 : bb.clip(from, to).map(from::distanceToSqr).orElse(0.0));
        }
        net.minecraft.world.phys.EntityHitResult result = vanilla;
        for (Player p : level.players()) {
            if (p == shooter) {
                continue;
            }
            AlignedBox box = realBox(p);
            if (box == null || !filter.original().test(p)) {
                continue;
            }
            Vec3 at = clipRealBox(box, from, to, inflate < 0.0F ? p.getPickRadius() : inflate);
            if (at != null && from.distanceToSqr(at) < best) {
                best = from.distanceToSqr(at);
                result = new net.minecraft.world.phys.EntityHitResult(p, at);
            }
        }
        return result;
    }

    /**
     * 21.12: условие ванильного поиска без игроков, у которых работает повёрнутый хитбокс (original - исходное).
     * The condition of the vanilla search without players whose turned hitbox works (original - the initial one).
     */
    public record SkipAligned(java.util.function.Predicate<net.minecraft.world.entity.Entity> original)
            implements java.util.function.Predicate<net.minecraft.world.entity.Entity> {
        @Override
        public boolean test(net.minecraft.world.entity.Entity e) {
            return original.test(e) && realBox(e) == null;
        }
    }

    /**
     * Повёрнутый хитбокс для обрезки движения (EntityMixin) или null.
     * The turned hitbox for clipping movement (EntityMixin), or null.
     */
    public static MovingSurfaces.Aligned alignedForClip(Player p) {
        MovingSurface c = alignedSurface(p);
        if (c == null || !p.isLocalPlayer()) {
            return null;
        }
        return new MovingSurfaces.Aligned(c, alignedLocalBox(p, c, state(p).alignedAxis), p.getBoundingBox());
    }

    /**
     * Конец тика своего игрока: выбрать ось повёрнутого хитбокса для постройки, к которой он прилип.
     * Ось - ближайшая локальная ось постройки к «верху» поверхности (target). При переходе с палубы на борт ось
     * меняется, только если новой коробке хватает места (как с поворотом мирового хитбокса, с тем же допуском
     * захвата - четверть ширины), иначе остаётся прежней.
     * End of the local player's tick: choose the axis of the turned hitbox for the structure he is attached to. The axis is
     * the structure's local axis closest to the surface's "up" (target). When passing from a deck to a side the axis changes
     * only if there is room for the new box (as with turning the world hitbox, with the same grabbing tolerance - a quarter
     * of the width), otherwise it stays as it was.
     */
    static void updateAlignedAxis(Player p, ClimbState s, Vec3 target) {
        MovingSurface c = s.carrier;
        if (c == null || !s.attached || !turnsHitbox(s, c)) {
            s.alignedAxis = null;
            s.alignedFor = null;
            return;
        }
        Vec3 up = c.equals(s.carrierNormalFor) && s.carrierNormalLocal != null
                // 19.12 (2): сторона в координатах штуки - не устаревает при её вращении
                // the side in the contraption's coordinates does not become outdated when it spins
                ? s.carrierNormalLocal
                : c.dirToLocal(target);
        if (up.lengthSqr() < 1.0E-10) {
            return;
        }
        Direction want = Direction.getNearest(up.x, up.y, up.z);
        if (!c.equals(s.alignedFor) || s.alignedAxis == null) {
            s.alignedFor = c;
            s.alignedAxis = want;
            return;
        }
        if (want == s.alignedAxis) {
            return;
        }
        AABB box = alignedLocalBox(p, c, want).deflate(1.0E-7 + p.getBbWidth() * 0.25);
        boolean[] blocked = {false};
        c.collectLocalBoxes(box, bb -> {
            if (bb.intersects(box)) {
                blocked[0] = true;
            }
        });
        if (!blocked[0]) {
            s.alignedAxis = want;
            return;
        }
        // 18.12: на ребре коробка в новом положении почти всегда чуть задевает блоки - раньше поворот отменялся,
        // старая коробка оставалась наполовину в блоках новой грани (провал модели, потом рывок выталкивания).
        // Теперь как ваниль: развернуть и вытолкнуть - ищем наименьший сдвиг наружу по новой оси (до половины ширины),
        // при котором коробка свободна, и сдвигаем игрока на него.
        // on an edge the box in the new position almost always touches blocks slightly - before, the turn was cancelled and
        // the old box stayed half inside the blocks of the new face (the model sank, then a jerk of pushing out). Now like
        // vanilla: turn and push out - look for the smallest outward shift along the new axis (up to half the width) at
        // which the box is free, and move the player by it.
        Vec3 outL = axisVec(want);
        double width = p.getBbWidth();
        AABB exact = alignedLocalBox(p, c, want).deflate(1.0E-7);
        for (double d = 0.02; d <= width * 0.5 + 1.0E-9; d += 0.02) {
            AABB moved = exact.move(outL.scale(d));
            boolean[] hit = {false};
            c.collectLocalBoxes(moved, bb -> {
                if (bb.intersects(moved)) {
                    hit[0] = true;
                }
            });
            if (!hit[0]) {
                Vec3 shift = c.dirToWorld(outL.scale(d));
                p.setPos(p.position().add(shift));
                s.alignedAxis = want;
                s.debugInfo = s.debugInfo + String.format(" | aligned hitbox turned, stepped out %.2f", d);
                return;
            }
        }
        s.debugInfo = s.debugInfo + " | no room to turn the aligned hitbox";
    }

    /**
     * Насколько опустить модель и камеру вдоль «верха» up (см. surfaceDrop) с учётом повёрнутого хитбокса:
     * на постройке кубик у ног ровный относительно неё, поэтому «верх» берётся в её координатах -
     * на палубе, к которой рамка уже повернулась, опускать не надо (0), как бы постройка ни была наклонена.
     * How far to lower the model and the camera along up (see surfaceDrop) with the turned hitbox taken into account: on a
     * structure the foot cube is straight relative to it, so "up" is taken in its coordinates - on a deck the frame has
     * already turned to there is nothing to lower (0), however tilted the structure is.
     */
    public static float surfaceDropFor(Player p, Vector3f up, float half) {
        return surfaceDropFor(p, up, half, 1.0F);
    }

    /**
     * То же для отрисовки на долю тика pt (19.12): «верх» переводится в координаты штуки по её позе на этот же момент
     * кадра - иначе между тиками рамка и поза штуки расходились, и модель на быстрой штуке немного уходила вниз.
     * The same for drawing at the tick fraction pt: "up" is converted to the contraption's coordinates by its pose at the
     * same moment of the frame - otherwise between ticks the frame and the contraption's pose diverged, and on a fast
     * contraption the model sank slightly.
     */
    public static float surfaceDropFor(Player p, Vector3f up, float half, float pt) {
        ClimbState st = state(p);
        // 22.12: плюс «провал» в песок душ и грязь (UnderFeet.updateSink)
        // plus "sinking" into soul sand and mud (UnderFeet.updateSink)
        return tiltDrop(p, up, half, pt) + Mth.lerp(pt, st.prevSink, st.sink);
    }

    private static float tiltDrop(Player p, Vector3f up, float half, float pt) {
        MovingSurface c = alignedSurface(p);
        if (c != null) {
            Quaternionf o = pt < 1.0F ? MovingSurfaces.orientationAt(c, pt) : null;
            Vec3 l;
            if (o != null) {
                Vector3f v = o.conjugate(new Quaternionf()).transform(new Vector3f(up));
                l = new Vec3(v.x, v.y, v.z);
            } else {
                l = c.dirToLocal(new Vec3(up.x, up.y, up.z));
            }
            double len = l.length();
            if (len > 1.0E-6) {
                return surfaceDrop(new Vector3f((float) (l.x / len), (float) (l.y / len), (float) (l.z / len)), half);
            }
        }
        return surfaceDrop(up, half);
    }

    /**
     * Повернуть хитбокс к оси axis вокруг кубика у ног: позиция ног сдвигается,
     * прошлые позиции (для интерполяции) сдвигаются так же. Одинаково считается на клиенте и сервере.
     * Turn the hitbox to axis around the foot cube: the feet position is shifted, and the previous positions (for
     * interpolation) are shifted the same way. Computed identically on the client and the server.
     */
    public static void switchAxis(Player p, ClimbState s, Direction axis) {
        if (s.boxAxis == axis) {
            return;
        }
        Vec3 feet = anchor(p).subtract(axisVec(axis).scale(p.getBbWidth() * 0.5));
        Vec3 d = feet.subtract(p.position());
        s.boxAxis = axis;
        p.setPos(feet);
        // чтобы интерполяция не прерывалась
        // keep interpolation continuous
        p.xo += d.x;
        p.yo += d.y;
        p.zo += d.z;
        p.xOld += d.x;
        p.yOld += d.y;
        p.zOld += d.z;
    }

    /**
     * Может ли сейчас работать физика лазания (в полёте креатива, на элитрах, верхом, во сне,
     * в режиме наблюдателя управляет ваниль).
     * Whether the climbing physics can work now (in creative flight, with elytra, riding, asleep and in spectator mode
     * vanilla is in charge).
     */
    public static boolean physicsActive(Player p, ClimbState s) {
        return s.active() // лазание включено или гравитация не вниз / climbing is on or gravity is not down
                && !p.getAbilities().flying
                && !p.isFallFlying()
                && !p.isPassenger()
                && !p.isSpectator()
                && !p.isSleeping()
                && !p.noPhysics;
    }

    /**
     * Включить/выключить режим лазания (вызывается и на клиенте, и на сервере).
     * Turn the climbing mode on or off (called both on the client and on the server).
     */
    public static void setEnabled(Player p, boolean enabled) {
        ClimbState s = state(p);
        if (s.enabled == enabled) {
            return;
        }
        s.enabled = enabled;
        s.keepUp = null;
        s.attached = false;
        s.lockedTarget = null;
        s.lockTicks = 0;
        s.jumpCooldown = 0;
        s.deckJump = null;
        p.refreshDimensions();
        float eye = fullEyeOffset(p);
        s.eyeOffset = eye;
        s.prevEyeOffset = eye;
    }

    // ------------------------------------------------------------------------------------------
    // тик
    // ticking

    /**
     * Первые тики после прыжка от движущейся структуры (начало тика, до шага игрока).
     * 1. Защита: скорость «от стены» по горизонтали не может стать больше силы прыжка. С кораблей Sable игрока
     *    «выстреливало» от борта (сильнее у высоких моделей) - лишняя скорость приходит не от нашего прыжка.
     *    Только для стен (нормаль почти горизонтальна): с днища игрок падает, и тяжесть законно разгоняет его вниз.
     * The first ticks after a jump off a moving structure (start of the tick, before the player's step). Protection: the
     * horizontal speed "away from the wall" cannot become greater than the jump power. Sable ships "launched" the player off
     * their side (tall models more strongly) - the extra speed does not come from our jump. Only for walls (the normal is
     * almost horizontal): from the underside the player falls, and gravity rightfully speeds him up downwards.
     */
    private static void watchDetach(Player p, ClimbState s) {
        if (s.detachTicks <= 0) {
            return;
        }
        s.detachTicks--;
        Vec3 n = s.detachNormal;
        Vec3 v = p.getDeltaMovement();
        Vec3 nh = new Vec3(n.x, 0.0, n.z);
        if (Math.abs(n.y) < 0.7 && nh.lengthSqr() > 1.0E-6) {
            nh = nh.normalize();
            double out = v.x * nh.x + v.z * nh.z;
            double limit = s.detachPower * Settings.detachSpeedLimit();
            if (out > limit) {
                v = v.subtract(nh.scale(out - limit));
                p.setDeltaMovement(v);
            }
        }
    }

    /**
     * Начало тика своего игрока (до его движения): запомнить прошлую рамку для плавной отрисовки
     * и перенести игрока вместе с движущейся структурой. Перенос делается дважды за тик - здесь и в конце тика мира
     * (ClimbClientEvents.onLevelTickPost, сразу после того, как штука Create повернулась): разные моды двигают свои
     * структуры в разные моменты тика. Так шаг игрока всегда считается против текущей позы структуры, а в отрисовке
     * игрок и структура находятся в одном тике.
     *
     * Start of the local player's tick (before his movement): remember the previous frame for smooth drawing and carry the
     * player along with a moving structure. The carry is done twice per tick - here and at the end of the world tick
     * (ClimbClientEvents.onLevelTickPost, right after a Create contraption has turned): different mods move their structures
     * at different moments of the tick. This way the player's step is always computed against the structure's current pose,
     * and in drawing the player and the structure are in the same tick.
     */
    public static void preTickLocal(Player p, ClimbState s) {
        s.prevFrame.set(s.frame);
        s.prevBodyTilt.set(s.bodyTilt);
        s.prevEyeOffset = s.eyeOffset;
        WallJump.tick(s);
        s.debugCarry = "";
        s.debugAsked = Vec3.ZERO;
        s.debugMoved = Vec3.ZERO;
        watchDetach(p, s);
        // Перенос и здесь, до шага: структура могла сдвинуться после переноса в конце прошлого тика мира
        // (корабль Sable двигается в другой момент тика, чем штука Create). Без этого сдвиг терялся:
        // после шага игрока его точка запоминалась уже относительно сдвинутого корабля, и игрока стаскивало.
        // Повторный перенос безопасен - игрок ставится в точку структуры, и если она не сдвинулась, он не двигается.
        // Carry here too, before the step: the structure could have moved after the carry at the end of the last world tick
        // (a Sable ship moves at another moment of the tick than a Create contraption). Without this the shift was lost:
        // after the player's step his point was remembered relative to the already moved ship, and the player was dragged
        // off. A repeated carry is safe - the player is put at the structure's point, and if it did not move, he does not
        // move.
        carryWithSurface(p, s);
        DeckJump.measure(p, s); // 26.12: как быстро корабль движется и вращается под ногами / how fast the ship moves and spins underfoot
        DeckJump.standing(p, s); // 26.12: прилип к палубе - «на земле», иначе игра не даёт прыгнуть / attached to a deck - "on ground", otherwise the game does not let him jump
        MovingSurface c = s.carrier;
        if (c != null && c.equals(s.carrierSaved)) {
            // точка игрока на структуре перед его шагом (после переноса): в конце тика к ней добавится только шаг
            // the player's point on the structure before his step (after the carry): at the end of the tick only the step
            // will be added to it
            s.carrierWorld = anchor(p);
            if (!s.carryPinned || s.carrierLocal == null) {
                // иначе точка уже точная (см. carryWithSurface)
                // otherwise the point is already exact (see carryWithSurface)
                s.carrierLocal = c.toLocal(s.carrierWorld);
            }
            s.carrierPreValid = true;
        }
    }

    /**
     * Главный тик клиента-владельца (конец тика игрока): поиск поверхности, поворот хитбокса,
     * поворот рамки, высота глаз, сброс урона от падения, захват стены элитрами.
     * The main tick of the owning client (end of the player's tick): surface search, turning the hitbox, turning the frame,
     * eye height, resetting fall damage, grabbing a wall with elytra.
     */
    public static void tickLocal(Player p, ClimbState s) {
        followCarrierTurnMidTick(p, s);
        fixWalkAndBob(p, s);
        // prevFrame и prevEyeOffset записаны в начале тика (preTickLocal), до переноса
        // prevFrame / prevEyeOffset are set at the start of the tick (preTickLocal), before the carry
        if (s.jumpCooldown > 0) {
            s.jumpCooldown--;
        }
        if (s.noPushOffTicks > 0) {
            s.noPushOffTicks--;
        }
        if (s.grabAssistTicks > 0) {
            s.grabAssistTicks--;
        }

        if (s.enabled && p.isFallFlying() && (p.horizontalCollision || (p.verticalCollision && !p.verticalCollisionBelow))) {
            // влетел в стену или потолок на элитрах: ухватиться (сервер прекращает полёт, увидев, что мы прилипли)
            // flew into a wall or ceiling with elytra: grab it (the server stops gliding when it sees us attached)
            p.stopFallFlying();
            s.jumpCooldown = 0;
        }

        // не прилип - «верх» по гравитации (для обычной гравитации - верх мира). В полёте креатива и на элитрах
        // управляет ваниль по осям мира, поэтому и рамка тогда ровно по миру.
        // not attached - "up" by gravity (for normal gravity - the world's up). In creative flight and with elytra vanilla
        // is in charge along the world axes, so the frame is then straight in the world too.
        boolean physics = physicsActive(p, s);
        // своя гравитация в полёте креатива и на элитрах: полёт тоже по её осям (GravityLogic.specialTravel),
        // поэтому рамка и хитбокс - по её «верху», но к поверхностям не прилипаем
        // own gravity in creative flight and with elytra: flight goes along its axes too (GravityLogic.specialTravel), so
        // the frame and the hitbox follow its "up", but we do not stick to surfaces
        boolean gravityFlight = s.hasCustomGravity() && (p.getAbilities().flying || p.isFallFlying())
                && !p.isPassenger() && !p.isSpectator() && !p.isSleeping() && !p.noPhysics;
        WallJump.check(p, s, physics);
        s.landTicks = WallJump.flying(s) ? 20 : Math.max(s.landTicks - 1, 0);
        // 23.12: прыгнул со стены или потолка - летит в том же положении (WallJump)
        // jumped off a wall or ceiling - flies in the same pose (WallJump)
        Vec3 target = WallJump.flying(s) ? s.keepUp : physics || gravityFlight ? s.gravityUp() : ClimbState.WORLD_UP;
        if (physics && DeckJump.flying(s) && Settings.keepPoseAfterJump()) {
            // 26.12: в прыжке с палубы тело остаётся наклонённым, как стояло (просьба автора)
            // in a jump off a deck the body stays tilted as it stood (the author's wish)
            target = DeckJump.up(s);
        }
        // 25.12: сидит - «верх» как у лодки или вагонетки, а не по своей гравитации
        // sitting - "up" as of the boat or minecart, not by own gravity
        Direction seat = com.catstope.gravityclimb.zone.VehicleGravity.seatUp(p);
        if (seat != null) {
            target = axisVec(seat);
        }
        boolean attached = false;
        if (physics) {
            Vec3 normal = probe(p, s, SurfaceProbe.VANILLA);
            if (normal == null && s.attached && s.carrier != null && s.jumpCooldown == 0
                    && s.movingGraceTicks < Settings.movingEdgeGrace() && !p.isInWater() && !p.isInLava()) {
                // переход через ребро постройки: поверхность на миг потерялась - держимся прежней грани и тянемся к ней
                // passing over a structure's edge: the surface is lost for a moment - hold the previous face and pull
                // towards it
                s.movingGraceTicks++;
                normal = s.surfaceNormal;
                s.debugInfo = s.debugInfo + " | holding the structure " + s.movingGraceTicks + "/" + Settings.movingEdgeGrace();
            } else if (normal != null) {
                s.movingGraceTicks = 0;
            }
            if (normal != null && s.carrier != null && !s.hasCustomGravity() && normal.y > 0.7071 && s.carrier.carriesNatively(p)
                    && !turnsHitbox(s, s.carrier)) {
                // 26.12: только там, где повёрнутый хитбокс не работает (корабль с изменённым масштабом). На обычном корабле при
                // /climb палуба тоже наша: ровный по миру хитбокс Sable съезжал с наклонённой палубы (проверено автором)
                // only where the turned hitbox does not work (a scaled ship). On an ordinary ship with /climb the deck is ours
                // too: Sable's world-straight hitbox slid off a tilted deck (checked by the author)
                // Палуба структуры, которая сама везёт игрока (корабль Sable): тут всё делает её мод - как с выключенным
                // /climb (везёт, наклоняет, наводит прицел по её блокам). Наша физика и наш наклон камеры поверх этого
                // давали скатывание, проваливание в палубу и сбитый прицел на чуть наклонённом корабле.
                // The deck of a structure that carries the player itself (a Sable ship): its mod does everything here - as
                // with /climb off (carries, tilts, aims at its blocks). Our physics and our camera tilt on top of this gave
                // sliding off, sinking into the deck and a wrong crosshair on a slightly tilted ship.
                s.debugInfo = s.debugInfo + " | deck: left to the mod";
                // запомнить корабль, пока стоим на палубе или только что сошли с неё на ребро (центр ещё над палубой);
                // после прыжка (скорость вверх) - нет: тогда за борт цепляться не надо
                // remember the ship while we stand on the deck or have just stepped off it onto the edge (the centre is
                // still above the deck); not after a jump (speed up): then there is no need to grab the side
                boolean stillOnDeck = p.onGround() || (s.nativeDeck == s.carrier && p.getDeltaMovement().y <= 0.0);
                s.nativeDeck = stillOnDeck ? s.carrier : null;
                normal = null;
            } else {
                s.nativeDeck = null; // держим сами, в воздухе или на обычных блоках / we hold him ourselves, in the air or on ordinary blocks
            }
            if (normal != null) {
                attached = true;
                s.keepUp = null;
                target = normal;
            } else {
                s.carrier = null;
            }
        } else {
            s.lockedTarget = null;
            s.lockTicks = 0;
            s.nativeDeck = null;
        }
        // повернуть хитбокс к поверхности (шаги по 90 градусов). Нет места - остаёмся на прежней поверхности.
        // turn the hitbox to the surface (90 degree steps). No room -> stay on the current surface.
        Direction want = s.active() ? Direction.getNearest(target.x, target.y, target.z) : Direction.UP;
        if (want != s.boxAxis && attached && s.enabled) {
            // 20.12: «залипание» оси хитбокса - переключаем, только если новая ось явно ближе к поверхности
            // (больше чем на ~6° сверх 45°). Иначе на наклоне 45° (наклонная лента) хитбокс метался «пол» <-> «стена»
            // и при каждом повороте выталкивался из блоков - игрока подбрасывало.
            // "stickiness" of the hitbox axis - switch only if the new axis is clearly closer to the surface (by more than
            // ~6 degrees over 45). Otherwise on a 45 degree slope (a sloped belt) the hitbox flipped between "floor" and
            // "wall" and was pushed out of blocks at every turn - the player was tossed.
            double keep = target.dot(axisVec(s.boxAxis));
            double next = target.dot(axisVec(want));
            if (next - keep < 0.1) {
                want = s.boxAxis;
            }
        }
        if (seat != null && s.boxAxis != seat) {
            // место в лодке проверяет сама игра; ждать, пока «поместится», нельзя - сидящий всегда чуть ниже днища
            // the game itself checks room in the boat; we must not wait until it "fits" - a sitting player is always
            // slightly below the bottom
            s.boxAxis = seat;
            p.setPos(p.position()); // точное место в этом же тике поставит лодка / the boat will set the exact place in this very tick
        }
        if (seat == null && want != s.boxAxis) {
            // отцепился - выпрямлять хитбокс, только когда он почти не задевает движущиеся структуры (см. boxFits)
            // detached - straighten the hitbox only when it hardly touches moving structures (see boxFits)
            if (boxFits(p, want, attached)) {
                switchAxis(p, s, want);
            } else if (s.landTicks > 0 && (attached || p.verticalCollision) && s.carrier == null && WallJump.turnFeetTo(p, s, want)) {
                // 23.12: приземлился после прыжка со стены, а встать мешают блоки - встаём там, где под телом есть место
                // landed after a wall jump, but blocks do not let him stand up - stand up where there is room under the body
                s.debugInfo = s.debugInfo + " | wall jump: stood up beside the obstacle";
            } else if (!attached && s.hasCustomGravity() && GravityLogic.switchAxisAroundCentre(p, s, want)) {
                s.debugInfo = s.debugInfo + " | gravity: hitbox turned around its centre";
            } else if (attached && s.carrier != null && s.carrier.replacesWorldBlocks()) {
                // 21.12 (3): на наклонной ленте с блоками сталкивается повёрнутый хитбокс, мировой ни на что не влияет:
                // не поместился (угол двух лент) - пусть остаётся, камеру к старой оси не тянем
                // on a sloped belt the turned hitbox collides with blocks and the world one affects nothing: it did not fit
                // (a corner of two belts) - let it stay, do not pull the camera to the old axis
                s.debugInfo = s.debugInfo + " | world hitbox kept";
            } else if (attached) {
                target = axisVec(s.boxAxis);
                s.lockedTarget = null;
                s.lockTicks = 0;
                s.debugInfo = s.debugInfo + " | no room to turn the hitbox";
            }
        }
        if (attached && (s.carrier == null ? target.y < 0.999 : !s.attached)) {
            // 29.12: на обычной стене - каждый тик, на постройке - один раз, когда ухватился: дальше её скорость нужна для прыжка
            // on an ordinary wall - every tick, on a structure - once, when he has grabbed it: later its speed is needed for a jump
            dropInherited.accept(p);
        }
        s.attached = attached;
        s.surfaceNormal = target;
        if (!attached) {
            s.carrier = null;
        }
        pushOutOfCarrier(p, s);
        rideSurface(p, s);
        rememberCarrierSide(s);
        updateAlignedAxis(p, s, target);
        rememberCarrier(p, s);

        // 22.12: Shift на краю - стоим на прежней грани, а рамка (камера, модель) чуть наклонена за край
        // 22.12: мелкий рельеф (лестница для маленькой модели) - рамка по среднему направлению (CalmView)
        // Shift at an edge - we stand on the previous face, and the frame (camera, model) leans slightly over the edge;
        // small relief (stairs for a small model) - the frame follows the average direction (CalmView)
        // 26.12: и на корабле Sable (peekOnStructure) / and on a Sable ship (peekOnStructure)
        if (attached && s.carrier != null && s.peekTarget == null) {
            s.peekTarget = peekOnStructure(p, s);
        }
        Vec3 view = target;
        boolean smooth = Settings.cameraSmooth() > 0.0F; // 31.12: камера догоняет сама (CameraSpring) / the camera catches up by itself
        if (!smooth && attached && s.carrier == null && s.rideMove.lengthSqr() < 1.0E-10 && s.peekTarget == null) {
            view = s.calmView.update(target, anchor(p));
        } else {
            s.calmView.reset();
        }
        // 31.12: камера медленнее обычной - правила поиска поверхности идут по своему «верху», а не за камерой
        // the camera is slower than the ordinary one - the surface search rules follow their own "up", not the camera
        s.ruleUp = s.calmView.isCalm() || smooth
                ? CalmView.turn(s.ruleUp != null ? s.ruleUp : s.up(), target) : null;
        if (s.calmView.isCalm()) {
            s.debugInfo = s.debugInfo + " | calm view";
        }
        boolean turnedSeat = seat != null && seat != Direction.UP;
        if (!turnedSeat || !(p.getVehicle() instanceof net.minecraft.world.entity.vehicle.Boat)) {
            Vec3 to = attached && s.peekTarget != null ? s.peekTarget : view;
            if (smooth) {
                turnSmoothly(s, to, p.getYRot());
            } else {
                s.spring.reset();
                s.frame.set(s.moveFrame()); // плавность только что выключили / smoothness has just been turned off
                s.bodyTilt.identity();
                rotateFrameToward(s.frame, to, p.getYRot(), Settings.cameraTurnSpeed(), Settings.cameraTurnMin(), Settings.cameraTurnMax());
            }
        }
        if (turnedSeat) {
            s.spring.reset();
            s.bodyTilt.identity();
        }
        if (turnedSeat) {
            com.catstope.gravityclimb.zone.VehicleGravity.turnRider(p, s, seat);
        } else {
            absorbTwist(p, s);
        }
        // рамка в координатах структуры - для переноса в следующем тике (carryWithSurface)
        // the frame in the structure's coordinates - for the carry in the next tick (carryWithSurface)
        Quaternionf carrierNow = attached && s.carrier != null ? MovingSurfaces.orientation(s.carrier) : null;
        s.carrierFrameLocal = carrierNow == null ? null : carrierNow.conjugate(new Quaternionf()).mul(s.frame).normalize();
        updateEye(p, s);

        if (attached) {
            p.resetFallDistance();
            if (p.isSwimming()) {
                p.setSwimming(false); // плавание с бегом стащило бы нас со стены / sprint-swimming would pull us off the wall
            }
        }
    }

    /**
     * Покачивание камеры и шаги: ваниль меряет путь только по X/Z мира, поэтому на стене
     * движение вверх-вниз не качало камеру. Пересчитываем вдоль поверхности.
     * View bobbing and steps: vanilla measures the path only by the world's X/Z, so on a wall moving up and down did not bob
     * the camera. Recomputed along the surface.
     */
    private static void fixWalkAndBob(Player p, ClimbState s) {
        if (ClimbState.isIdentity(s.frame) && ClimbState.isIdentity(s.bodyTilt)) {
            return;
        }
        Quaternionf toLocal = s.moveFrame().conjugate();
        Vec3 ride = rideThisTick(p, s); // 21.12: лента везёт - это не шаги / a belt carries him - these are not steps
        Vector3f d = toLocal.transform(new Vector3f((float) (p.getX() - p.xo - ride.x), (float) (p.getY() - p.yo - ride.y),
                (float) (p.getZ() - p.zo - ride.z)));
        float walked = Mth.sqrt(d.x * d.x + d.z * d.z) * 0.6F;
        float vanillaWalked = p.walkDist - p.walkDistO;
        p.walkDist = p.walkDistO + walked;
        p.moveDist += walked - vanillaWalked;

        Vec3 dm = p.getDeltaMovement();
        Vector3f v = toLocal.transform(new Vector3f((float) dm.x, (float) dm.y, (float) dm.z));
        float f = p.onGround() && !p.isDeadOrDying() && !p.isSwimming() ? Math.min(0.1F, Mth.sqrt(v.x * v.x + v.z * v.z)) : 0.0F;
        p.bob = p.oBob + (f - p.oBob) * 0.4F;
    }

    /**
     * Тик чужого игрока на клиенте: берём рамку и высоту глаз, полученные по сети.
     * Tick of another player on the client: take the frame and the eye height received over the network.
     */
    /**
     * Что отправить в сеть о структуре, к которой прилип свой игрок: её номер, точку центра кубика у ног
     * и рамку в её координатах. Только пока мы его возим (стена/потолок); на полу структура везёт его сама.
     * What to send over the network about the structure the local player is attached to: its id, the point of the foot cube
     * centre and the frame in its coordinates. Only while we carry him (wall/ceiling); on the floor the structure carries
     * him itself.
     */
    public static com.catstope.gravityclimb.network.ClimbNetwork.Carrier carrierForNet(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        if (c == null || !s.attached || floorLeftToStructure(s) || c.netKey() == null) {
            return com.catstope.gravityclimb.network.ClimbNetwork.Carrier.NONE;
        }
        Quaternionf orient = MovingSurfaces.orientation(c);
        if (orient == null) {
            return com.catstope.gravityclimb.network.ClimbNetwork.Carrier.NONE;
        }
        Vec3 local = c.toLocal(anchor(p));
        Quaternionf lf = orient.conjugate(new Quaternionf()).mul(s.frame).normalize();
        return new com.catstope.gravityclimb.network.ClimbNetwork.Carrier(c.netKey(), local.x, local.y, local.z, lf.x, lf.y, lf.z, lf.w,
                (byte) (s.alignedAxis != null && c.equals(s.alignedFor) ? s.alignedAxis : Direction.UP).get3DDataValue());
    }

    /**
     * Чужой игрок на стене/потолке движущейся структуры (клиент наблюдателя, конец тика мира - после того,
     * как структура повернулась): поставить его на свою копию структуры по присланной точке и рамке в её координатах.
     * Иначе он стоял бы там, где был по данным сервера с задержкой, и отставал бы от быстро вращающейся штуки.
     * Another player on a wall or ceiling of a moving structure (the observer's client, end of the world tick - after the
     * structure has turned): put him on our copy of the structure by the point and the frame sent in its coordinates.
     * Otherwise he would stand where he was by the delayed server data and lag behind a fast spinning contraption.
     */
    public static void anchorRemote(Player p, ClimbState s) {
        if (s.netCarrierKey == null || !s.active()) {
            return;
        }
        MovingSurface c = MovingSurfaces.resolve(p.level(), s.netCarrierKey);
        if (c == null) {
            return;
        }

        Quaternionf orient = MovingSurfaces.orientation(c);
        if (orient == null) {
            return;
        }
        if (c.carriesNatively(p)) {
            // мод самой постройки передаёт этого игрока относительно неё (Sable tracking): наша только рамка
            // the structure's own mod networks this player relative to it (Sable tracking): only the frame is ours
            Quaternionf orient0 = MovingSurfaces.orientation(c);
            if (orient0 != null) {
                s.frame.set(orient0.mul(s.netCarrierFrame, new Quaternionf()).normalize());
                s.tiltFromNet();
            }
            return;
        }
        Vec3 target = c.toWorld(s.netCarrierLocal);
        Vec3 feet = target.subtract(anchor(p).subtract(p.position()));
        if (!Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z) || feet.distanceToSqr(p.position()) > 64.0) {
            // устаревшие данные: слишком далеко от места, где игрок по словам сервера
            // stale data far away from where the server says the player is
            return;
        }
        p.setPos(feet);
        // отменить ванильное сглаживание к старой позиции
        // cancel the vanilla smoothing toward the old position
        p.lerpTo(feet.x, feet.y, feet.z, p.getYRot(), p.getXRot(), 0);
        s.frame.set(orient.mul(s.netCarrierFrame, new Quaternionf()).normalize());
        s.tiltFromNet();
    }

    /**
     * Сервер: игрок висит на стене/потолке движущейся структуры (по данным его клиента) - попросить её мод
     * везти его самому (Sable: привязать к кораблю), чтобы и сервер, и другие игроки видели его на корабле.
     * Server: the player hangs on a wall or ceiling of a moving structure (by his client's data) - ask its mod to carry him
     * itself (Sable: bind to the ship), so that both the server and other players see him on the ship.
     */
    public static void holdOnServer(Player p, ClimbState s) {
        if (s.pearlTicks > 0) {
            s.pearlTicks--; // только что улетел жемчугом (letGoForPearl) / has just flown away with a pearl (letGoForPearl)
            return;
        }
        if (!s.active() || !s.attached || s.netCarrierKey == null) {
            return;
        }
        MovingSurface c = MovingSurfaces.resolve(p.level(), s.netCarrierKey);
        if (c != null && c.isValid()) {
            c.holdPlayer(p);
        }
    }

    /**
     * 29.12: жемчуг уносит игрока - забыть постройку (штуку Create, корабль Sable), к которой он прилип. Раньше мод принимал
     * перенос ближе 16 блоков за обычный сдвиг и ставил игрока обратно на запомненное место постройки.
     * Вызывается на сервере (перед самим переносом) и на клиенте (пакет GrabS2C приходит раньше новой позиции). Поза остаётся,
     * дальше игрок хватается за то, куда попал, - хоть за ту же постройку. Сервер ещё несколько тиков не привязывает его сам:
     * по сети могут идти старые данные клиента.
     * A pearl takes the player away - forget the structure (a Create contraption, a Sable ship) he is attached to. Before, the
     * mod took a move shorter than 16 blocks for an ordinary shift and put the player back at the remembered place of the
     * structure. Called on the server (right before the teleport) and on the client (the GrabS2C packet comes before the new
     * position). The pose stays, then the player grabs what he has hit - even the same structure. For several more ticks the
     * server does not bind him: old data of the client may still be on the way.
     */
    public static void letGoForPearl(Player p, ClimbState s) {
        if (p.level().isClientSide) {
            if (s.carrier != null) {
                s.carrier.releasePlayer(p);
            }
            if (s.nativeDeck != null) {
                s.nativeDeck.releasePlayer(p);
            }
            s.carrier = null;
            s.carrierSaved = null;
            s.carrierLocal = null;
            s.carrierWorld = null;
            s.carrierFrameLocal = null;
            s.carrierPreValid = false;
            s.shipPointLocal = null;
            s.nativeDeck = null;
            s.deckJump = null;
            s.movingGraceTicks = 0;
        } else {
            MovingSurface c = s.netCarrierKey == null ? null : MovingSurfaces.resolve(p.level(), s.netCarrierKey);
            if (c != null) {
                c.releasePlayer(p);
            }
            s.netCarrierKey = null;
            s.pearlTicks = 10;
        }
    }

    public static void tickRemote(Player p, ClimbState s) {
        s.prevFrame.set(s.frame);
        s.prevEyeOffset = s.eyeOffset;
        s.frame.set(s.netFrame);
        s.prevBodyTilt.set(s.bodyTilt);
        s.tiltFromNet(); // 31.12: модель поворачивается сразу, как у самого игрока / the model turns at once, as for the player himself
        s.eyeOffset = s.netEyeOffset;
    }

    // ------------------------------------------------------------------------------------------
    // поиск поверхности
    // surface search

    /**
     * Кандидат в поверхность: зазор до хитбокса, расстояние от центра кубика у ног, мировая нормаль,
     * коробка (в мире; для движущейся структуры - описанная вокруг повёрнутой коробки), ближайшая точка,
     * настоящая ли это грань (а не ребро) и чья это поверхность (null - обычный мир).
     * A surface candidate: the gap to the hitbox, the distance from the foot cube centre, the world normal, the box (in the
     * world; for a moving structure - the one around the turned box), the nearest point, whether it is a real face (not an
     * edge) and whose surface it is (null - the ordinary world).
     */
    record Candidate(double gap, double dist, Vec3 normal, AABB box, Vec3 point, boolean face, MovingSurface surface) {}

    /**
     * Поиск поверхности. Возвращает нормаль, к которой надо прилипнуть, или null.
     * Порядок правил: кулдаун прыжка; Shift в лесах/лианах (слезть); сбор кандидатов (ближайшие точки
     * коробок к центру кубика у ног); слишком далеко - null; ближайшая поверхность (без усреднения -
     * иначе тряска на стыках блоков); Shift - держаться текущей грани; низкий уступ - шагнуть вниз;
     * внутренний угол - залезть на стену, в которую давим (только настоящая грань, не перешагиваемая);
     * жидкости - только ухватиться у поверхности.
     *
     * Surface search. Returns the normal to stick to, or null. Order of the rules: the jump cooldown; Shift in
     * scaffolding/vines (climb down); collecting candidates (the points of boxes nearest to the foot cube centre); too far -
     * null; the nearest surface (no averaging - otherwise it shakes at block joints); Shift - hold the current face; a low
     * ledge - step down; an inner corner - climb onto the wall we push into (only a real face that cannot be stepped over);
     * liquids - grab only at the surface.
     */
    static Vec3 probe(Player p, ClimbState s, SurfaceProbe surfaces) {
        s.debugEntries.clear();
        s.debugIntent = null;
        s.debugInfo = "";
        s.peekTarget = null;
        if (s.jumpCooldown > 0 && !WallJump.flying(s)) {
            s.debugInfo = "jump cooldown " + s.jumpCooldown;
            return null;
        }
        if (s.attached && p.isShiftKeyDown() && p.onClimbable() && s.surfaceNormal.y < 0.999
                && (s.surfaceNormal.y < -0.5 || p.level().getBlockState(BlockPos.containing(anchor(p))).is(Blocks.SCAFFOLDING))) {
            s.jumpCooldown = 4;
            s.debugInfo = "sneak in scaffolding/vines: climbing down";
            return null;
        }
        AABB box = footCube(p);
        double hx = box.getXsize() * 0.5, hy = box.getYsize() * 0.5, hz = box.getZsize() * 0.5;
        double scale = box.getXsize() / Config.CLIMB_BOX_SIZE;
        double cx = (box.minX + box.maxX) * 0.5, cy = (box.minY + box.maxY) * 0.5, cz = (box.minZ + box.maxZ) * 0.5;

        // стоим на палубе, которую везёт её мод (Sable), - для поиска это всё равно что держаться за корабль:
        // иначе на ребре палубы мод корабля уже отпускал игрока, а мы ещё не подхватывали, и он падал
        // we stand on a deck carried by its mod (Sable) - for the search it is the same as holding on to the ship: otherwise
        // at the deck's edge the ship's mod already let the player go and we had not picked him up yet, and he fell
        boolean onDeck = s.nativeDeck != null;
        double allowedGap = (s.attached || onDeck || s.grabAssistTicks > 0)
                ? Math.max(Settings.detachGap() * scale, stepHeight(p) + 0.05 * scale)
                : Settings.attachGap() * scale;
        if ((s.attached && s.carrier != null) || onDeck) {
            // держимся за движущуюся постройку: на её рёбрах зазор на миг вырастает - ищем дальше, чтобы не сорваться
            // holding on to a moving structure: at its edges the gap grows for a moment - search farther so as not to fall
            // off
            allowedGap = Math.max(allowedGap, Settings.movingHoldGap() * scale);
        }
        AABB area = box.inflate(allowedGap + 0.05 * scale);

        List<Candidate> candidates = new ArrayList<>();
        AABB inside = box.deflate(1.0E-3);
        surfaces.collect(p, area, bb -> {
            if (bb.intersects(inside)) {
                // уже внутри (на нас закрылась дверь...): это не поверхность, ваниль даст выйти
                // already inside it (a door closed on us...): not a surface, vanilla lets us walk out
                return;
            }
            double qx = Mth.clamp(cx, bb.minX, bb.maxX);
            double qy = Mth.clamp(cy, bb.minY, bb.maxY);
            double qz = Mth.clamp(cz, bb.minZ, bb.maxZ);
            double dx = cx - qx, dy = cy - qy, dz = cz - qz;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < 1.0E-7) {
                return; // центр внутри коробки, направления нет / centre inside the box, no usable direction
            }
            double nx = dx / d, ny = dy / d, nz = dz / d;
            // расстояние между хитбоксом и коробкой вдоль n (опорная функция хитбокса)
            // distance between the hitbox and the box along n (support function of the hitbox)
            double gap = d - (hx * Math.abs(nx) + hy * Math.abs(ny) + hz * Math.abs(nz));
            Vec3 n = new Vec3(nx, ny, nz);
            candidates.add(new Candidate(gap, d, n, bb, new Vec3(qx, qy, qz), isFace(n), null));
        });
        if (MovingSurfaces.any()) {
            collectMoving(p, new Vec3(cx, cy, cz), hx, hy, hz, area, candidates, alignedSurface(p));
        }
        if (WallJump.flying(s)) {
            candidates.removeIf(c -> !WallJump.canGrab(p, s, c.normal));
            if (candidates.isEmpty()) {
                s.debugInfo = "wall jump: keeping the pose";
                return null;
            }
        }
        if (s.enabled && MovingSurfaces.any()) {
            // 21.12 (стык): боковая грань продолжения соседа, спрятанная внутри наклонной плиты, - не поверхность
            // joint: a side face of a neighbour's continuation hidden inside the sloped slab is not a surface
            for (MovingSurface r : MovingSurfaces.replacing(p, area)) {
                r.collectJointBoxes(bb -> candidates.removeIf(c -> c.surface == null && c.face && c.box.equals(bb)
                        && r.hiddenJointFace(bb, c.normal)));
            }
        }
        if (p.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)) {
            // 20.12: левитация несёт к «верху» гравитации - держаться можно только за «потолок» (грань, смотрящую вниз
            // по своей гравитации). Со стены и с «пола» отпускаем: игрок взлетает и прилипает, долетев до потолка.
            // levitation carries to the "up" of gravity - only the "ceiling" can be held (a face looking down by own
            // gravity). Walls and the "floor" are released: the player rises and sticks on reaching the ceiling.
            Vec3 levUp = s.gravityUp();
            candidates.removeIf(c -> c.normal.dot(levUp) > -0.7071);
            if (s.attached && s.surfaceNormal.dot(levUp) > -0.7071) {
                // 20.12 (2): отпустили стену/пол - лёгкий толчок от поверхности и вверх, и 3 тика не цепляемся.
                // Без этого игрок, стоя на месте, иногда так и оставался у поверхности, пока не сдвинется.
                // let go of a wall/floor - a light push off the surface and up, and no grabbing for 3 ticks. Without this a
                // player standing still sometimes stayed at the surface until he moved.
                p.setDeltaMovement(p.getDeltaMovement().add(s.surfaceNormal.scale(0.08)).add(levUp.scale(0.05)));
                s.jumpCooldown = 3;
                s.debugInfo = "levitation: let go";
                return null;
            }
            if (candidates.isEmpty()) {
                s.debugInfo = "levitation: only ceilings";
            }
        }
        if (!s.enabled) {
            // своя гравитация без /climb: держимся только за «пол» своей гравитации (грань, смотрящую навстречу ей),
            // как обычный игрок за пол. Стены, потолки и рёбра не в счёт: сошёл с края - падаешь в сторону гравитации.
            // Грани движущихся построек (Create, корабли Aeronautics) повёрнуты вместе с постройкой: их «пол» - грань,
            // наклонённая от «верха» гравитации не больше чем на 45 градусов (как склон, на котором ещё стоишь).
            // Иначе на корабле, повёрнутом не по сетке, игрок не прилипал к палубе и сползал по ней, падая вбок.
            // А если игрок уже стоит на постройке, он держится за ту же её грань при любом крене (перекат корабля):
            // отпускает только прыжок или край грани - как при лазании.
            // own gravity without /climb: hold only the "floor" of own gravity (the face looking against it), like an
            // ordinary player holds the floor. Walls, ceilings and edges do not count: stepped off an edge - you fall in the
            // direction of gravity. Faces of moving structures (Create, Aeronautics ships) are turned together with the
            // structure: their "floor" is a face tilted from the "up" of gravity by at most 45 degrees (like a slope one
            // still stands on). Otherwise on a ship turned off the grid the player did not stick to the deck and slid along
            // it, falling sideways. And if the player already stands on a structure, he holds the same face of it at any
            // roll (a ship rolling over): only a jump or the face's edge lets him go - as in climbing.
            Vec3 floorUp = s.gravityUp();
            MovingSurface holding = s.attached ? s.carrier : null;
            Vec3 holdingNormal = s.surfaceNormal;
            // край блока: ниже он отсеется, а для Shift нужен
            // a block edge: it will be dropped below, but Shift needs it
            Candidate rim = nearestRim(candidates, floorUp);
            candidates.removeIf(c -> {
                if (!c.face) {
                    return true;
                }
                if (c.surface != null && c.surface == holding && c.normal.dot(holdingNormal) > 0.9) {
                    return false; // та же грань той же постройки, что и в прошлом тике / the same face of the same structure as in the last tick
                }
                return c.normal.dot(floorUp) < (c.surface != null ? 0.7071 : 0.99);
            });
            // 22.12: середина ног уже за краем блока, но подошва ещё на нём - стоим, как в ванилле, пока не сойдём
            // целиком. Раньше игрок со своей гравитацией срывался, когда за край выходила только половина ног.
            // the middle of the feet is already beyond the block edge, but the sole is still on it - we stand, as in
            // vanilla, until we step off completely. Before, a player with own gravity fell off when only half of the feet
            // was beyond the edge.
            if (candidates.isEmpty() && holding == null && !p.isInWater() && !p.isInLava()
                    && !p.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)
                    && axisVec(s.boxAxis).dot(floorUp) > 0.999
                    && standsOn(p, box, floorUp, s.attached ? 0.15 * scale : Settings.attachGap() * scale)) {
                s.carrier = null;
                s.lockedTarget = null;
                s.lockTicks = 0;
                if (p.isShiftKeyDown()) {
                    s.peekTarget = peekOver(p, box, rim, floorUp);
                }
                s.debugInfo = "on the rim of the floor";
                return floorUp;
            }
        }
        // 18.12 (план PLAN_LOCAL_COORDS, шаг 2): верность своей штуке. Пока прилип к штуке Create при лазании,
        // поверхность ищем только среди её блоков, если среди них есть хоть одна в пределах досягаемости.
        // Лог: у края лопасти быстрой мельницы мод выбирал блок другой штуки (чуть ближе торца своей лопасти),
        // переставал везти игрока с мельницей - и игрок падал.
        // (plan PLAN_LOCAL_COORDS, step 2): loyalty to one's own contraption. While attached to a Create contraption in
        // climbing, the surface is searched for only among its blocks if at least one of them is within reach. Log: at the
        // blade edge of a fast windmill the mod chose a block of another contraption (slightly closer than the end of its
        // own blade), stopped carrying the player with the windmill - and the player fell.
        MovingSurface own = s.enabled && s.attached && s.carrier != null && s.carrier.alignsHitbox() ? s.carrier : null;
        // 19.12 (3): зазор до ЧУЖИХ граней (блоки мира, соседние штуки) меряем повёрнутой коробкой - ею игрок и двигается.
        // Ровный по миру кубик на наклонной штуке выпирает меньше повёрнутого (до 0.22): повёрнутая коробка уже упиралась
        // в стену мира, а по ровному кубику до неё оставалось 0.1-0.2, «касания» не было - со штуки нельзя было сойти.
        // the gap to FOREIGN faces (world blocks, neighbouring contraptions) is measured by the turned box - the player
        // moves by it. On a tilted contraption the world-straight cube sticks out less than the turned one (by up to 0.22):
        // the turned box already ran into the world's wall, while by the straight cube there was 0.1-0.2 left, there was no
        // "touch" - it was impossible to step off the contraption.
        if (own != null && s.alignedAxis != null && own.equals(s.alignedFor)) {
            Vec3[] ax = alignedAxesWorld(own);
            if (ax != null) {
                for (int i = 0; i < candidates.size(); i++) {
                    Candidate c = candidates.get(i);
                    if (own.equals(c.surface)) {
                        continue;
                    }
                    double support = hx * (Math.abs(c.normal.dot(ax[0])) + Math.abs(c.normal.dot(ax[1])) + Math.abs(c.normal.dot(ax[2])));
                    candidates.set(i, new Candidate(c.dist - support, c.dist, c.normal, c.box, c.point, c.face, c.surface));
                }
            }
        }
        if (own != null) {
            boolean ownNear = false;
            for (Candidate c : candidates) {
                if (own.equals(c.surface) && c.gap <= allowedGap) {
                    ownNear = true;
                    break;
                }
            }
            if (ownNear) {
                int before = candidates.size();
                // 19.12 (стык двух штук, шаг 2, вторая версия). Чужие грани - соседней штуки Create и обычных блоков
                // мира - оставляем, только если игрок их КАСАЕТСЯ (зазор <= 0.05) и:
                // а) жмёт в эту грань (внутренний угол: упёрся в стену Б или в стену мира), или
                // б) сейчас стоит на ребре своей штуки (внешний угол: перекатывается вокруг её ребра) - тогда чужая
                // грань, которой коснулся, важнее ребра своей штуки (иначе катился вокруг ребра прямо в блоки Б,
                // и с наклонной штуки нельзя было сойти на обычные блоки - мод огибал ребро штуки).
                // Просто чуть более близкая штука, которой не касаешься, не в счёт (край лопасти быстрой мельницы).
                // После перехода 10 тиков нельзя вернуться на прежнюю штуку (лог: А -> Б -> А -> Б, поддёргивание).
                // joint of two contraptions, step 2, second version. Foreign faces - of a neighbouring Create contraption
                // and of ordinary world blocks - are kept only if the player TOUCHES them (gap <= 0.05) and:
                // a) pushes into this face (an inner corner: ran into wall B or into the world's wall), or
                // b) now stands on an edge of his own contraption (an outer corner: rolls around its edge) - then the
                // foreign face he touched matters more than the edge of his own contraption (otherwise he rolled around the
                // edge right into the blocks of B, and it was impossible to step off a tilted contraption onto ordinary
                // blocks - the mod went around the contraption's edge).
                // A contraption that is just slightly closer and is not touched does not count (the blade edge of a fast
                // windmill). After the passage the previous contraption cannot be returned to for 10 ticks (log: A -> B -> A
                // -> B, twitching).
                double touch = 0.05 * scale;
                Vec3 intentNow = moveIntentWorld(p, s);
                Candidate ownBest = null;
                for (Candidate c : candidates) {
                    if (own.equals(c.surface) && (ownBest == null || c.dist < ownBest.dist)) {
                        ownBest = c;
                    }
                }
                boolean ownOnEdge = ownBest != null && !ownBest.face;
                if (s.switchTicks > 0) {
                    s.switchTicks--;
                }
                Object back = s.switchTicks > 0 ? s.switchFrom : null;
                Object rideBack = s.rideBackTicks > 0 ? s.switchFrom : null;
                if (s.rideBackTicks > 0) {
                    s.rideBackTicks--;
                }
                boolean[] otherTouched = {false};
                // 21.12 (стык): стоим на наклонной ленте. На блоки мира (соседняя лента, пол) переходим:
                // - упёрлись в грань и жмём в неё клавишами;
                // - упёрлись в грань, и в неё везёт лента: только если это пол или другая едущая лента (в стену - стоим);
                // - перекатываемся через ребро плиты, и соседняя грань уже не дальше самой плиты (верхний угол стыка).
                // joint: we stand on a sloped belt. We pass to world blocks (a neighbouring belt, the floor) if:
                // - we ran into a face and push into it with the keys;
                // - we ran into a face and the belt carries into it: only if it is a floor or another running belt (into a
                // wall - we stand);
                // - we roll over the slab's edge and the neighbouring face is no farther than the slab itself (the upper
                // corner of the joint).
                boolean slab = own.replacesWorldBlocks();
                // куда везла, а не сколько провезла: упёршись в угол, игрок не сдвигается, но переходить надо
                // where it was carrying, not how far it carried: having run into a corner the player does not move, but he
                // must pass over
                Vec3 ownRide = s.carrierRideTick == p.tickCount ? s.carrierRideWant : Vec3.ZERO;
                Vec3 rideDir = slab && ownRide.lengthSqr() > 1.0E-10 ? ownRide.normalize() : null;
                double ownDist = ownBest == null ? 0.0 : ownBest.dist;
                Vec3 floorUpNow = s.gravityUp();
                Vec3 ownNormal = s.surfaceNormal;
                // 21.12 (5): куда движемся в сумме - ходьба и ход ленты. Раньше в углу клавиши и лента решали каждый за себя:
                // лента переводила на соседнюю грань, клавиши против хода - сразу обратно, и игрока дёргало на стыке
                // where we move in total - walking and the belt's run. Before, in a corner the keys and the belt decided
                // each for itself: the belt passed the player to the neighbouring face, the keys against the run - right
                // back, and he twitched at the joint
                Vec3 net = slab ? netMove(p, intentNow, ownRide) : intentNow;
                Vec3 going = net != null && net.lengthSqr() > 1.0E-8 ? net.normalize() : null;
                candidates.removeIf(c -> {
                    if (own.equals(c.surface)) {
                        return false;
                    }
                    if (c.surface != null && own.equals(c.surface.host())) {
                        return false; // 26.12: наклонная лента на своём корабле - решает стык ниже / a sloped belt on our ship - the joint below decides
                    }
                    if (slab && (isBase(own, c.surface) || c.surface != null && c.surface.replacesWorldBlocks())) {
                        // 21.12 (3): соседняя наклонная лента и вставка между лентами - по тем же правилам
                        // a neighbouring sloped belt and an insert between belts - by the same rules
                        if (c.surface != null && (c.surface.equals(back)
                                || c.surface.hiddenFace(c.surface.dirToLocal(c.normal)))) {
                            // только что оттуда, или торец, спрятанный под вставкой
                            // has just come from there, or an end hidden under the insert
                            return true;
                        }
                        boolean near = c.gap <= touch;
                        boolean ridBack = intentNow == null && c.surface != null && c.surface.equals(rideBack);
                        // в сумме - в эту грань, а не от неё
                        // in total - into this face and not away from it
                        boolean into = net != null && net.dot(c.normal) < 0.0;
                        boolean keys = near && into && intentNow != null && -intentNow.dot(c.normal) > Settings.climbPush();
                        boolean carried = near && into && rideDir != null && -rideDir.dot(c.normal) > Settings.climbPush()
                                // пол, пологое продолжение пути (поворот не круче ~50°) или другая едущая лента
                                // a floor, a gentle continuation of the path (a turn no steeper than ~50 degrees) or another
                                // running belt
                                && (c.normal.dot(floorUpNow) > 0.7 || c.normal.dot(ownNormal) > 0.65 || movesPlayer(p, c))
                                // соседняя лента не должна везти обратно в этот же угол
                                // the neighbouring belt must not carry back into the same corner
                                && !movesInto(p, c, ownNormal);
                        // через ребро - только вперёд: грань, от которой уезжаем, обратно не берём (на малой скорости мигало)
                        // over an edge - only forward: the face we are leaving is not taken back (it flickered at low speed)
                        boolean over = ownOnEdge && (!p.isShiftKeyDown() || intentNow != null) && (going == null || going.dot(c.normal) > -0.3) && (near || c.dist <= ownDist + 0.002 * scale);
                        if (c.face && (keys || (!ridBack && (carried || over)))) {
                            otherTouched[0] = true;
                            return false;
                        }
                        return true;
                    }
                    boolean kind = c.surface == null || c.surface.alignsHitbox();
                    if (!kind || c.gap > touch) {
                        return true;
                    }
                    if (!c.face && !ownOnEdge) {
                        // 19.12 (3): на ребро соседней штуки - только со своего ребра (внешний угол)
                        // onto an edge of a neighbouring contraption - only from an edge of our own (an outer corner)
                        return true;
                    }
                    if (back != null && c.surface != null && c.surface.owner() == back) {
                        return true; // только что ушли с этой штуки / has just left this contraption
                    }
                    boolean pushes = c.face && intentNow != null && -intentNow.dot(c.normal) > Settings.climbPush();
                    if (pushes || ownOnEdge) {
                        otherTouched[0] = true;
                        return false;
                    }
                    return true;
                });
                if ((ownOnEdge || slab) && otherTouched[0]) {
                    // внешний угол: с ребра своей штуки - на чужую грань
                    // an outer corner: from an edge of our contraption onto a foreign face
                    candidates.removeIf(c -> own.equals(c.surface));
                    s.debugInfo = "edge of own structure: onto the touching surface";
                } else if (candidates.size() < before) {
                    s.debugInfo = "own structure only (" + (before - candidates.size()) + " other surfaces ignored)";
                }
            }
        }
        boolean atJoint = false;
        // 26.12: то же на корабле: своя опора - корабль (base), а плита стоит вместо его блоков
        // the same on a ship: our support is the ship (base), and the slab stands in place of its blocks
        MovingSurface base = own;
        boolean hostsSlab = own != null && candidates.stream().anyMatch(c -> c.surface != null && own.equals(c.surface.host()));
        if (s.enabled && s.attached && MovingSurfaces.any() && (own == null && s.carrier == null || hostsSlab)) {
            // 21.12 (стык): держимся за блоки мира, рядом наклонная лента. Она бывает ближе своей ленты (после схода с неё),
            // и «ближайшая поверхность» перекидывала бы туда-сюда. На плиту переходим, только если:
            // а) перекатываемся через ребро, и плита уже не дальше него (верхний угол стыка), или
            // б) упёрлись в неё и жмём - клавишами или ходом своей ленты (нижний угол стыка).
            // joint: holding on to world blocks with a sloped belt nearby. It may be closer than our own belt (after
            // stepping off it), and "the nearest surface" would throw the player back and forth. We pass to the slab only
            // if: a) we roll over an edge and the slab is no farther than it (the upper corner of the joint), or b) we ran
            // into it and push - with the keys or by our belt's run (the lower corner of the joint).
            Candidate world = null;
            for (Candidate c : candidates) {
                boolean ours = base == null ? c.surface == null || !c.surface.replacesWorldBlocks() : base.equals(c.surface);
                if (ours && c.gap <= allowedGap && (world == null || c.dist < world.dist)) {
                    world = c;
                }
            }
            MovingSurface left = s.switchTicks > 0 && s.switchFrom instanceof MovingSurface m ? m : null;
            if (s.switchTicks > 0 && own == null) {
                s.switchTicks--;
            }
            if (world != null) {
                Vec3 keysDir = moveIntentWorld(p, s);
                Vec3 beltDir = s.rideMove.lengthSqr() > 1.0E-10 ? s.rideMove.normalize() : null;
                // 21.12 (5): решает общее движение, а не клавиши и лента порознь
                // the total movement decides, not the keys and the belt separately
                Vec3 net = netMove(p, keysDir, s.rideMove);
                for (int i = candidates.size() - 1; i >= 0; i--) {
                    Candidate c = candidates.get(i);
                    if (c.surface == null || !c.surface.replacesWorldBlocks() || !isBase(c.surface, base)) {
                        continue;
                    }
                    boolean joint = c.surface.nearJoint(c.point);
                    if (!joint && !c.surface.equals(left)) {
                        continue; // не у стыка - как раньше / not at a joint - as before
                    }
                    if (joint && c.surface.hiddenFace(c.surface.dirToLocal(c.normal))) {
                        candidates.remove(i); // торец плиты под соседней лентой / the end of the slab under a neighbouring belt
                        atJoint = true;
                        continue;
                    }
                    boolean over = joint && !world.face && c.face && c.dist <= world.dist + 0.002 * scale;
                    boolean push = c.face && c.gap < Settings.attachGap() * scale && net != null && net.dot(c.normal) < 0.0
                            && ((keysDir != null && -keysDir.dot(c.normal) > Settings.climbPush())
                            || (beltDir != null && -beltDir.dot(c.normal) > Settings.climbPush() && movesPlayer(p, c)));
                    if (over && (!p.isShiftKeyDown() || keysDir != null)) {
                        Candidate drop = world;
                        candidates.removeIf(o -> o == drop || (java.util.Objects.equals(o.surface, base) && !o.face && o.dist >= c.dist - 0.002 * scale));
                        atJoint = true;
                        break;
                    }
                    if (!push) {
                        candidates.remove(i);
                    }
                    atJoint |= joint;
                }
            }
        }
        if (candidates.isEmpty()) {
            s.debugInfo = "no surface nearby";
            return null;
        }

        double minGap = Double.MAX_VALUE;
        for (Candidate c : candidates) {
            minGap = Math.min(minGap, c.gap);
        }
        s.debugMinGap = minGap;
        if (minGap > allowedGap) {
            s.debugInfo = String.format("too far: gap %.3f > %.3f", minGap, allowedGap);
            for (Candidate c : candidates) {
                s.debugEntries.add(new ClimbState.DebugEntry(c.point, c.normal, c.gap, 0));
            }
            return null;
        }

        // 22.12: при сглаженной камере правила - не по её наклону
        // with a smoothed camera the rules do not follow its tilt
        Vec3 up = s.ruleUp != null ? s.ruleUp : s.up();

        // 1) нормаль поверхности - направление от ближайшей её точки к центру хитбокса. На ровных поверхностях это точно (и
        // на стыках блоков), а вокруг внешних рёбер поворачивается плавно. Не усредняем: соседние блоки на стыке наклоняли
        // бы её на несколько градусов, и камера бы качалась.
        // 1) the surface normal is the direction from the closest surface point to the hitbox centre.
        // This is exact on flat surfaces (also across block seams) and turns smoothly around outer edges.
        // No averaging: neighbouring blocks at a seam would tilt it by a few degrees and make the camera wobble.
        double minDist = Double.MAX_VALUE;
        for (Candidate c : candidates) {
            minDist = Math.min(minDist, c.dist);
        }
        double tie = minDist + 0.002 * scale;
        Candidate chosen = null;
        double bestDot = -2.0;
        for (Candidate c : candidates) {
            // поверхности на одинаковом расстоянии (внутренний угол): оставляем ту, на которой уже стоим
            // equally close surfaces (an inner corner): keep the one we are already standing on
            if (c.dist <= tie) {
                double dot = c.normal.dot(up);
                if (dot > bestDot) {
                    bestDot = dot;
                    chosen = c;
                }
            }
        }
        Vec3 normal = chosen.normal;
        String reason = "closest surface";
        boolean trueSurface = false;
        s.onTrueSurface = false;
        if (chosen.surface == null && SurfaceMotions.any() && s.enabled) {
            // 20.12: поверхность, у которой коллизия искажает нормаль (наклонная лента - ступеньки): берём настоящую.
            // Блок - по центру кусочка коллизии (он всегда внутри своего блока; точка касания на стыке могла
            // попасть в соседний блок - тогда ленту не узнавали и нормаль снова скакала)
            // a surface whose collision distorts the normal (a sloped belt is steps): take the real one. The block is found
            // by the centre of the collision piece (it is always inside its block; the touch point at a joint could get into
            // the neighbouring block - then the belt was not recognized and the normal jumped again)
            BlockPos at = MovingSurfaces.realBlock(p, BlockPos.containing(chosen.box.getCenter()));
            Vec3 real = at == null ? null : SurfaceMotions.surfaceNormalAt(p, at, p.level().getBlockState(at), chosen.normal);
            if (real != null) {
                normal = real;
                reason = "true surface (belt slope)";
                trueSurface = true;
                s.onTrueSurface = true;
            }
        }

        // Shift: остаёмся на текущей поверхности, через внешние рёбра не перекатываемся (как ванильный Shift у края)
        // sneaking: stay on the current surface, do not roll over outer edges (like vanilla sneaking at a ledge)
        boolean sneaking = p.isShiftKeyDown();
        if (sneaking && s.attached) {
            // держимся настоящей грани, на которой стоим (не направления ребра - оно тянуло бы вбок)
            // stay on the real face we stand on (never on an edge direction, that would pull us sideways)
            Vec3 face = nearestAxis(s.surfaceNormal);
            for (Candidate c : candidates) {
                if (c.gap < Settings.attachGap() * scale * 2.0 && c.face) {
                    if (c.surface == null && c.normal.dot(face) > 0.999) {
                        normal = face;
                        reason = "sneak: keep face";
                        break;
                    }
                    if (c.surface != null && c.normal.dot(s.surfaceNormal) > 0.99) {
                        // повёрнутая структура: её грань не совпадает с осями мира
                        // a turned structure: its face does not match the world axes
                        normal = c.normal;
                        reason = "sneak: keep face (moving)";
                        break;
                    }
                }
            }
            // 22.12: середина ног вышла за край, но подошва ещё на блоке. Ближайшим стало ребро, и игрок, постояв,
            // перекатывался. Держимся прежней грани намертво, а камера и модель чуть заглядывают за край.
            // the middle of the feet went beyond the edge, but the sole is still on the block. The edge became the nearest,
            // and after standing a while the player rolled over. We hold the previous face firmly, and the camera and the
            // model look slightly over the edge.
            if (s.carrier == null && chosen.surface == null && !chosen.face && !atJoint && !trueSurface
                    && standsOn(p, box, face, 0.15 * scale) && !overBeltEnd(p, chosen)) {
                normal = face;
                reason = "sneak: held at the edge";
                s.peekTarget = peekOver(p, box, chosen, face);
            }
        }

        // ось, вдоль которой игрок сейчас стоит (пол, стена или потолок), если она ровная
        // the axis the player currently stands along (floor, wall or ceiling), if it is a straight one
        Vec3 standAxis = Math.max(Math.abs(up.x), Math.max(Math.abs(up.y), Math.abs(up.z))) > 0.99 ? nearestAxis(up) : null;
        double stepHeight = stepHeight(p);

        // сходим с низкого уступа (лестница вниз, плита, уступы капельника): шагаем вниз, как в ванилле, а не перекатываемся
        // вокруг мелкого ребра. Работает на полу, стенах и потолке.
        // walking off a low ledge (stairs down, a slab, the ledges of dripstone): step down like vanilla
        // instead of rolling around the little edge. Works on floors, walls and ceilings.
        double along = standAxis == null ? 0.0 : normal.dot(standAxis);
        if (!sneaking && !trueSurface && !atJoint && standAxis != null && along > 0.05 && along < 0.99999 && s.lockedTarget == null) {
            Vec3 h = normal.subtract(standAxis.scale(along));
            if (h.lengthSqr() > 1.0E-6) {
                h = h.normalize();
                double half = hx; // этот хитбокс - куб / the hitbox is a cube
                double drop = stepHeight + 0.05;
                Vec3 top = new Vec3(cx, cy, cz).add(h.scale(half + 0.05)).subtract(standAxis.scale(half + 0.01));
                Vec3 bottom = top.subtract(standAxis.scale(drop));
                AABB below = new AABB(top, bottom).inflate(0.05);
                boolean[] ground = {false};
                surfaces.collect(p, below, bb -> {
                    if (bb.intersects(below)) {
                        ground[0] = true;
                    }
                });
                if (ground[0]) {
                    s.lockedTarget = null;
                    s.lockTicks = 0;
                    s.debugInfo = "low ledge: step down";
                    s.carrier = carrierFor(s, candidates, standAxis, chosen);
                    fillDebug(s, candidates, chosen, null);
                    return standAxis;
                }
            }
        }

        Vec3 intent = moveIntentWorld(p, s);
        // 22.12: ступеньки, на которые игрок ШАГАЕТ (шаг не ниже ступеньки), - не рёбра и не стенки (onStairs)
        // stairs the player STEPS on (his step is not lower than the stair) are neither edges nor walls (onStairs)
        boolean wasStepping = s.steppingDown;
        s.steppingDown = false;
        if (s.attached && s.carrier == null && chosen.surface == null && !trueSurface && !atJoint && standAxis != null
                && s.lockedTarget == null && s.rideMove.lengthSqr() < 1.0E-10 && !p.isInWater() && !p.isInLava()
                && along > -0.05 && along < 0.99999
                && (along > 0.05 || intent == null || -intent.dot(normal) <= Settings.climbPush())
                && onStairs(p, s, box, standAxis, normal, along, stepHeight + 0.05 * scale, scale, intent, wasStepping)) {
            s.peekTarget = null;
            fillDebug(s, candidates, chosen, null);
            return standAxis;
        }

        // 2) внутренний угол: перейти на стену, которой касаемся и в которую игрок жмёт
        // 2) inner corner: switch to a touching wall the player pushes into
        Vec3 netIntent = intent != null && s.attached && s.rideMove.lengthSqr() > 1.0E-10 ? netMove(p, intent, s.rideMove) : null;
        boolean rideIntent = false;
        if (intent == null && s.attached && s.rideMove.lengthSqr() > 1.0E-10) {
            rideIntent = true;
            // 20.12 (5): клавиш не жмём, но везёт лента - «жмём» туда, куда она везёт: довезла до стены (внутренний
            // угол, например прямоугольник из лент) - переходим на стену, дальше везёт лента на ней
            // no keys pressed, but a belt carries - we "push" where it carries: it brought us to a wall (an inner corner,
            // for example a rectangle of belts) - pass to the wall, and the belt on it carries further
            intent = s.rideMove.normalize();
        }
        if (intent != null) {
            Vec3 wall = null;
            double bestPush = Settings.climbPush();
            for (Candidate c : candidates) {
                // low obstacles (slabs, stairs, the small ledges of dripstone) are stepped over, not climbed onto
                // (на движущихся структурах уступы не перешагиваем: проверка места идёт по блокам мира)
                boolean steppable = c.surface == null && standAxis != null
                        && canStepOver(p, p.getBoundingBox(), standAxis, heightAlong(c.box, box, standAxis), stepHeight, intent);
                if (!steppable && c.face && c.gap < Settings.attachGap() * scale
                        // 21.12: наклонная лента стоит ровно под 45° (0.707) - на неё тоже переходим
                        // a sloped belt stands at exactly 45 degrees (0.707) - pass onto it too
                        && c.normal.dot(up) < (c.surface != null && c.surface.replacesWorldBlocks() ? 0.95 : 0.7)
                        && (!rideIntent || movesPlayer(p, c))) {
                    // 20.12 (7): «жмёт» лента (клавиш не жмём) - переходим только на другую движущуюся поверхность
                    // (другую ленту); в обычную стену и боковину соседней ленты просто упираемся
                    // the belt "pushes" (no keys pressed) - pass only onto another moving surface (another belt); against an
                    // ordinary wall or the side of a neighbouring belt we just stop
                    double push = -intent.dot(c.normal);
                    if (netIntent != null && netIntent.dot(c.normal) >= 0.0) {
                        // 21.12 (5): жмём в стену, но лента уносит от неё быстрее
                        // we push into the wall, but the belt carries away from it faster
                        continue;
                    }
                    if (push > bestPush) {
                        bestPush = push;
                        wall = c.normal;
                    }
                }
            }
            if (wall != null) {
                s.lockedTarget = wall;
                s.lockTicks = 12;
            }
            s.debugIntent = intent;
        }

        // держим выбранную стену, пока рамка до неё не довернётся (чтобы не метаться между полом и стеной)
        // keep the chosen wall until the frame has turned onto it (no flapping between floor and wall)
        if (s.lockedTarget != null) {
            boolean stillThere = false;
            for (Candidate c : candidates) {
                if (c.gap < 0.1 * scale && c.face && c.normal.dot(s.lockedTarget) > 0.999) {
                    stillThere = true;
                    break;
                }
            }
            if (stillThere && s.lockTicks > 0 && up.dot(s.lockedTarget) < 0.9986 /*
 * около 3 градусов
 * ~3 deg
 */) {
                normal = s.lockedTarget;
                reason = "inner corner: climbing onto wall";
                s.lockTicks--;
            } else {
                s.lockedTarget = null;
                s.lockTicks = 0;
            }
        }
        // вода и лава: в жидкости не ползаем, но у поверхности можно ухватиться за стену и вылезти (спасение, если упал в
        // лаву). Сполз обратно так, что голова ушла под поверхность, - отпускаем.
        // water / lava: you do not crawl in liquids, but at the surface you can grab a wall and climb out
        // (a safety net when you fall into lava). Crawl back down until the head goes under -> let go.
        if (p.isInWater() || p.isInLava()) {
            boolean headUnder = p.isEyeInFluid(FluidTags.WATER) || p.isEyeInFluid(FluidTags.LAVA);
            if (!s.attached) {
                if (headUnder || s.lockedTarget == null || Math.abs(s.lockedTarget.y) > 0.5) {
                    s.debugInfo = headUnder ? "head under the surface: swim" : "in liquid: swim (push into a wall to grab it)";
                    fillDebug(s, candidates, chosen, s.lockedTarget);
                    return null;
                }
                normal = s.lockedTarget;
                reason = "in liquid: grabbed the wall";
                s.noPushOffTicks = Settings.liquidGrabGrace();
            } else if (headUnder || (normal.y > 0.99 && s.lockedTarget == null)) {
                s.lockedTarget = null;
                s.lockTicks = 0;
                s.debugInfo = "back in the liquid: let go, swimming";
                fillDebug(s, candidates, chosen, null);
                return null;
            }
        }

        MovingSurface carrierBefore = s.carrier;
        s.carrier = carrierFor(s, candidates, normal, chosen);
        if (carrierBefore != null && !carrierBefore.equals(s.carrier)) {
            // 19.12: ушли с этой штуки (на другую или на блоки мира) - 10 тиков на неё не возвращаемся
            // left this contraption (for another or for world blocks) - do not return to it for 10 ticks
            s.switchFrom = carrierBefore.owner();
            s.switchTicks = 10;
            // медленная лента за 10 тиков ещё не увозит от угла: не возвращать, пока не проедет ~0.5 блока
            // a slow belt does not carry away from the corner in 10 ticks: do not return until it has gone ~0.5 of a block
            double rideSpeed = s.carrierRideTick == p.tickCount ? s.carrierRideWant.length() : 0.0;
            s.rideBackTicks = rideSpeed > 1.0E-5 ? Mth.clamp((int) Math.ceil(0.5 / rideSpeed), 10, 60) : 0;
        }
        if (s.carrier != null) {
            reason = reason + " [moving]";
            String nat = s.carrier.debugNative(p);
            if (nat != null && s.carrier.replacesWorldBlocks()) {
                reason = reason + " (" + nat + ")"; // 20.12 (шаг 2): размеры плиты наклонной ленты - в F3 / sizes of the sloped belt's slab - on F3
            }
        }
        s.debugInfo = reason;
        fillDebug(s, candidates, chosen, s.lockedTarget);
        return normal;
    }

    /**
     * 22.12: стоит ли игрок ещё хоть краешком подошвы на блоках мира: сдвигаем кубик у ног на depth «вниз» (против face)
     * и смотрим, упрётся ли он. Та же проверка, по которой Shift не пускает дальше края (backOffFromEdge).
     * Whether the player still stands on world blocks with at least the edge of the sole: shift the foot cube by depth
     * "down" (against face) and see whether it runs into something. The same check by which Shift does not let past the edge
     * (backOffFromEdge).
     */
    private static boolean standsOn(Player p, AABB cube, Vec3 face, double depth) {
        return !p.level().noCollision(p, cube.deflate(1.0E-4).move(face.scale(-depth)));
    }

    /**
     * 22.12: ближайшая поверхность - ребро или бок ступеньки, а не «пол» axis. Обычная ли это лестница, на которой «низ»
     * менять не надо? Раньше на ней игрок начинал перекатываться на бок ступеньки и тут же обратно - камеру качало.
     *  1) Под подошвой пусто, но опора есть в пределах шага down: сошёл со ступеньки, сейчас встанет на нижнюю. Уже
     *     спускаясь (wasStepping), на бегу пролетает и дальше - тогда смотрим на два шага.
     *  2) Подошва ещё на ребре, а прямо под серединой ног, в пределах шага, есть нижняя ступенька.
     *  3) Подошва на ребре, а идёт игрок ОТ этого края (поднимается: край позади).
     * На настоящем краю (опоры близко нет, игрок идёт через него) - false, перекат как обычно.
     *
     * The nearest surface is an edge or a side of a step, not the "floor" axis. Is it an ordinary staircase on which "down"
     * need not be changed? Before, the player started to roll onto the side of a step and right back - the camera swayed.
     * 1) Nothing under the sole, but there is support within the step down: he stepped off a stair and is about to stand on
     * the lower one. When already going down (wasStepping), running he flies farther too - then we look two steps down.
     * 2) The sole is still on the edge, and right under the middle of the feet, within a step, there is a lower stair.
     * 3) The sole is on the edge, and the player walks AWAY from this edge (going up: the edge is behind).
     * On a real edge (no support nearby, the player walks over it) - false, a roll as usual.
     */
    private static boolean onStairs(Player p, ClimbState s, AABB cube, Vec3 axis, Vec3 normal, double along, double down,
                                    double scale, Vec3 intent, boolean wasStepping) {
        Level level = p.level();
        if (!standsOn(p, cube, axis, 0.02 * scale)) {
            double reach = wasStepping ? down * 2.0 : down;
            if (level.noCollision(p, cube.deflate(1.0E-4).expandTowards(axis.scale(-reach)))) {
                return false;
            }
            s.steppingDown = true;
            s.debugInfo = "stepping down";
            return true;
        }
        if (along <= 0.05) {
            return false;
        }
        Vec3 under = cube.getCenter().subtract(axis.scale(cube.getXsize() * 0.5 + 0.01));
        if (!level.noCollision(p, new AABB(under, under.subtract(axis.scale(down))).inflate(1.0E-3))) {
            s.debugInfo = "stairs: next step below";
            return true;
        }
        Vec3 out = normal.subtract(axis.scale(along));
        if (intent != null && out.lengthSqr() > 1.0E-6 && intent.dot(out.normalize()) < -0.1) {
            s.debugInfo = "stairs: edge behind";
            return true;
        }
        return false;
    }

    /**
     * 22.12: ближайший край блока мира под ногами (не грань, а ребро или угол), если «пол» смотрит в сторону face.
     * The nearest edge of a world block underfoot (not a face but an edge or a corner) if the "floor" looks towards face.
     */
    private static Candidate nearestRim(List<Candidate> candidates, Vec3 face) {
        Candidate best = null;
        for (Candidate c : candidates) {
            if (c.surface == null && !c.face && c.normal.dot(face) > 0.5 && (best == null || c.dist < best.dist)) {
                best = c;
            }
        }
        return best;
    }

    /**
     * 22.12: куда наклонить камеру и модель, чтобы «заглянуть» за край rim, стоя на грани face. Направление от ребра к
     * середине ног и так плавно отклоняется от face, чем дальше игрок высунулся (на самом краю - 45 градусов); берём
     * от этого часть (Settings.peekAmount). Null - не наклоняться: края нет или сразу за ним низкая ступенька.
     * Where to tilt the camera and the model to "look" over the edge rim while standing on the face face. The direction from
     * the edge to the middle of the feet already deviates smoothly from face the farther the player leans out (at the very
     * edge - 45 degrees); we take a part of it (Settings.peekAmount). Null - do not lean: there is no edge or there is a low
     * step right behind it.
     */
    private static Vec3 peekOver(Player p, AABB cube, Candidate rim, Vec3 face) {
        if (rim == null) {
            return null;
        }
        double along = rim.normal.dot(face);
        if (along < 0.5) {
            return null;
        }
        Vec3 out = rim.normal.subtract(face.scale(along));
        if (out.lengthSqr() < 1.0E-6) {
            return null;
        }
        // низкая ступенька за краем: с неё и на Shift сходят, как в ванилле, - заглядывать некуда
        // a low step beyond the edge: it can be stepped onto with Shift too, as in vanilla - nowhere to look over
        double half = cube.getXsize() * 0.5;
        Vec3 beyond = cube.getCenter().add(out.normalize().scale(half)).subtract(face.scale(half));
        AABB low = new AABB(beyond, beyond.subtract(face.scale(stepHeight(p) + 0.05 * half))).inflate(0.02 * half);
        if (!p.level().noCollision(p, low)) {
            return null;
        }
        return face.add(out.scale(Settings.peekAmount() / along)).normalize();
    }

    /**
     * 26.12: Shift у края корабля - куда наклонить камеру и модель, чтобы заглянуть за край, или null. Там, где с Shift ходят
     * (sneakWalks): на штуках Create игрок стоит на месте, там не наклоняем. Ноги не двигаем, наклон только у рамки.
     * Sneaking at a ship's edge - where to lean the camera and the model to look over the edge, or null. Only where Shift walks
     * (sneakWalks): on Create contraptions the player stands still, no lean there. The feet do not move, only the frame leans.
     */
    private static Vec3 peekOnStructure(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        Vec3 nL = s.carrierNormalLocal;
        if (!p.isShiftKeyDown() || !s.enabled || nL == null || !c.equals(s.carrierNormalFor) || !c.isValid() || !isFace(nL)
                || c.replacesWorldBlocks() || !turnsHitbox(s, c)) {
            return null;
        }
        Vec3 at = c.toLocal(anchor(p));
        if (!c.sneakWalks(p, at, nL)) {
            return null;
        }
        Vec3 lean = peekLocal(p.getBbWidth(), c, at, nL, c.sneakRollAxis(p, at, nL), Settings.peekAmount());
        Vec3 world = lean == null ? null : c.dirToWorld(lean);
        return world == null || world.lengthSqr() < 1.0E-8 ? null : world.normalize();
    }

    /**
     * 26.12: наклонённый «верх» у края в координатах постройки или null. В каждую из четырёх сторон меряем, сколько до края от
     * середины ног: полширины и дальше - ровно, у самого края - полный наклон amount. За стену и через торец ленты (там с Shift
     * перекатываются, axis - ось ленты) не заглядываем.
     * The leaned "up" at an edge in the structure's coordinates, or null. In each of the four directions we measure how far the edge
     * is from the middle of the feet: half a width and farther - no lean, at the very edge - the full lean amount. We do not look
     * past a wall or over the end of a belt (Shift rolls over there, axis is the belt's axis).
     */
    static Vec3 peekLocal(double width, MovingSurface c, Vec3 at, Vec3 nL, Vec3 axis, double amount) {
        double half = width * 0.5;
        Vec3 lean = Vec3.ZERO;
        for (Direction d : Direction.values()) {
            Vec3 dir = axisVec(d);
            if (Math.abs(dir.dot(nL)) > 0.5 || axis != null && Math.abs(dir.dot(axis)) < 0.35
                    || blocksUnder(c, at, dir.scale(half), nL, half)) {
                continue;
            }
            // стена за краем: наклоняться некуда / a wall beyond the edge: nowhere to lean
            Vec3 beyond = at.add(dir.scale(half + 0.1 * width));
            boolean[] wall = {false};
            c.collectLocalBoxes(new AABB(beyond, beyond).inflate(half * 0.5), bb -> wall[0] = true);
            if (wall[0]) {
                continue;
            }
            // до края - делением пополам / the distance to the edge - by halving
            double near = 0.0, far = half;
            for (int i = 0; i < 6; i++) {
                double mid = (near + far) * 0.5;
                if (blocksUnder(c, at, dir.scale(mid), nL, half)) {
                    near = mid;
                } else {
                    far = mid;
                }
            }
            lean = lean.add(dir.scale(1.0 - near / half));
        }
        double strength = lean.length();
        if (strength < 1.0E-3) {
            return null;
        }
        return nL.add(lean.scale(amount / Math.max(1.0, strength))).normalize();
    }

    /**
     * Кандидаты с движущихся структур (штуки Create и т.п.). Блоки структуры стоят ровно в её локальных
     * координатах: переводим туда центр кубика у ног, ищем ближайшие точки коробок, а точку и нормаль
     * возвращаем в мир. Зазор считается по мировой нормали и настоящему (осевому) хитбоксу.
     * В отличие от мира, коробки, в которые хитбокс слегка влез, не отбрасываем: структура выталкивает
     * игрока сама уже после нашего тика, и иначе он отцеплялся бы каждый раз, когда она на него наехала.
     * aligned - постройка, с которой игрок сталкивается повёрнутым хитбоксом (может быть null): для её блоков
     * зазор считается по кубику у ног, ровному относительно неё (по ЛОКАЛЬНОЙ нормали). Тогда прилипание
     * прижимает игрока к наклонённой палубе всей гранью кубика, а не углом мирового хитбокса.
     *
     * Candidates from moving structures (Create contraptions and the like). The structure's blocks stand straight in its
     * local coordinates: the foot cube centre is converted there, the nearest points of boxes are found, and the point and
     * the normal are returned to the world. The gap is counted by the world normal and the real (axis-aligned) hitbox.
     * Unlike the world, boxes the hitbox slightly got into are not dropped: the structure pushes the player out itself after
     * our tick, and otherwise he would detach every time it ran into him. aligned - the structure with which the player
     * collides by the turned hitbox (may be null): for its blocks the gap is counted by the foot cube straight relative to
     * it (by the LOCAL normal). Then sticking presses the player to a tilted deck with the whole face of the cube, not with
     * a corner of the world hitbox.
     */
    private static void collectMoving(Player p, Vec3 centre, double hx, double hy, double hz, AABB area, List<Candidate> out,
                                      MovingSurface aligned) {
        ClimbState st = state(p);
        MovingSurfaces.find(p, area, surface -> {
            // 19.12: сторона, на которой стоит игрок (в координатах штуки) - см. ClimbState.carrierNormalLocal
            // the side the player stands on (in the contraption's coordinates) - see ClimbState.carrierNormalLocal
            Vec3 side = surface.equals(aligned) && surface.equals(st.carrierNormalFor) ? st.carrierNormalLocal : null;
            Vec3 c = surface.toLocal(centre);
            AABB localArea = MovingSurfaces.localBounds(surface, area);
            surface.collectLocalBoxes(localArea, bb -> {
                double qx = Mth.clamp(c.x, bb.minX, bb.maxX);
                double qy = Mth.clamp(c.y, bb.minY, bb.maxY);
                double qz = Mth.clamp(c.z, bb.minZ, bb.maxZ);
                Vec3 dl = new Vec3(c.x - qx, c.y - qy, c.z - qz);
                double d = dl.length();
                if (d < 1.0E-7) {
                    return; // центр внутри блока структуры - направления нет / the centre is inside a block of the structure - there is no direction
                }
                Vec3 nLocal = dl.scale(1.0 / d);
                if (isFace(nLocal) && surface.hidesFace(bb, nLocal)) {
                    return; // 26.12: спрятана в наклонной ленте на корабле / hidden inside a sloped belt on a ship
                }
                Vec3 n = surface.dirToWorld(nLocal);
                double len = n.length();
                if (len < 1.0E-7) {
                    return;
                }
                n = n.scale(1.0 / len);
                double gap = surface.equals(aligned)
                        ? d - (hx * Math.abs(nLocal.x) + hy * Math.abs(nLocal.y) + hz * Math.abs(nLocal.z))
                        : d - (hx * Math.abs(n.x) + hy * Math.abs(n.y) + hz * Math.abs(n.z));
                if (side != null && gap < -0.01 && nLocal.dot(side) < -0.5) {
                    // ноги в блоках, а эта грань смотрит в обратную сторону: это другая сторона тонкого паруса/стенки,
                    // сквозь которую игрока протащило бы прижатие (лог 19.12: центр перескакивал через парус каждый тик)
                    // the feet are inside blocks, and this face looks the opposite way: it is the other side of a thin sail
                    // or wall through which pressing would drag the player (log: the centre jumped through the sail every
                    // tick)
                    return;
                }
                Vec3 point = surface.toWorld(new Vec3(qx, qy, qz));
                out.add(new Candidate(gap, d, n, MovingSurfaces.worldBounds(surface, bb), point, isFace(nLocal), surface));
            });
        });
    }

    /**
     * Чья поверхность выбрана: ближайший кандидат с той же нормалью (если игрок залезает на стену
     * штуки с земли, выбранная нормаль - это стена, а не пол, на котором он стоит).
     * Whose surface is chosen: the nearest candidate with the same normal (if the player climbs a contraption's wall from
     * the ground, the chosen normal is the wall and not the floor he stands on).
     */
    private static MovingSurface carrierFor(ClimbState s, List<Candidate> candidates, Vec3 normal, Candidate chosen) {
        Candidate best = null;
        if (chosen != null && chosen.normal.dot(normal) > 0.99) {
            // 19.12 (3): выбранная поверхность и есть та, на которой стоим (раньше при равной нормали могла победить
            // соседняя штука, когда выбраны блоки мира, - игрок «стоял» на блоках мира, а хитбокс и прижатие оставались от штуки)
            // the chosen surface is the very one we stand on (before, with an equal normal a neighbouring contraption could
            // win when world blocks were chosen - the player "stood" on world blocks, while the hitbox and the pressing
            // remained from the contraption)
            s.carrierGap = chosen.gap;
            s.carrierNormal = chosen.normal;
            return chosen.surface;
        }
        for (Candidate c : candidates) {
            if (c.normal.dot(normal) > 0.99 && (best == null || c.gap < best.gap)) {
                best = c;
            }
        }
        if (best == null) {
            best = chosen;
        }
        s.carrierGap = best.gap;
        s.carrierNormal = best.normal;
        return best.surface;
    }

    /**
     * Обрезать ли движение игрока о блоки движущихся структур (миксин в Entity.move).
     * Только у своего игрока на клиенте, пока он висит на стене/потолке структуры:
     * ванильное движение блоки штук не видит, и прилипание вдавливало его внутрь, а выталкивание
     * самой штукой (по кратчайшему направлению) бросало его сквозь доски и на другие грани.
     * На полу движение не трогаем - там игроком занимается сама штука.
     *
     * Whether to clip the player's movement against blocks of moving structures (mixin into Entity.move). Only for the local
     * player on the client while he hangs on a structure's wall or ceiling: vanilla movement does not see contraption
     * blocks, and sticking pressed him inside, while being pushed out by the contraption itself (along the shortest
     * direction) threw him through planks and onto other faces. On the floor the movement is not touched - the contraption
     * itself takes care of the player there.
     */
    /**
     * Игрок стоит на полу структуры ровно (рамка единичная, хитбокс вертикальный) - тогда раньше его всегда возила
     * сама структура (Create сталкивает и везёт стоящих на полу). 18.12: кроме структур с повёрнутым хитбоксом
     * (Create): на быстро вращающейся мельнице лопасть на миг становилась «полом», игрок отдавался Create, тот на
     * такой скорости его не удерживал - игрок стоял в воздухе, а лопасть проходила сквозь него. Их возим всегда сами.
     * The player stands straight on a structure's floor (the frame is identity, the hitbox is vertical) - then the structure
     * itself always used to carry him (Create collides and carries those standing on the floor). Except structures with the
     * turned hitbox (Create): on a fast spinning windmill a blade became the "floor" for a moment, the player was handed
     * over to Create, which did not hold him at such a speed - the player stood in the air and the blade passed through him.
     * Those we always carry ourselves.
     * 26.12: корабль Sable - наш при /climb, в том числе палуба; без /climb его пол - за Sable (turnsHitbox).
     * A Sable ship is ours with /climb, including the deck; without /climb its floor is Sable's (turnsHitbox).
     */
    static boolean floorLeftToStructure(ClimbState s) {
        return ClimbState.isIdentity(s.frame) && s.boxAxis == Direction.UP
                && !(s.carrier != null && turnsHitbox(s, s.carrier));
    }

    public static boolean clipsMoving(Player p) {
        if (SKIP_MOVING_CLIP.get() || !p.level().isClientSide || !p.isLocalPlayer() || !MovingSurfaces.any()) {
            return false;
        }
        ClimbState s = state(p);
        return s.active() && s.attached && s.carrier != null && physicsActive(p, s)
                && !floorLeftToStructure(s);
    }

    /**
     * Игрок, которого сейчас возим МЫ (на стене/потолке движущейся структуры), и эта структура.
     * Миксин совместимости по ним отключает собственный перенос структуры (Create возит игрока сам,
     * считая, что тот стоит на полу, - вместе с нашим переносом игрок уезжал бы вдвое быстрее и сползал).
     * Только клиент: сервер позицию игрока не считает.
     * The player whom WE carry now (on a wall or ceiling of a moving structure) and this structure. By them the
     * compatibility mixin turns off the structure's own carry (Create carries the player itself assuming he stands on the
     * floor - together with our carry he would go twice as fast and slide off). Client only: the server does not compute the
     * player's position.
     */
    public static volatile Player carriedPlayer;
    public static volatile Object carriedBy;

    /**
     * 26.12: привязка своего игрока к постройке, которую возит её мод (корабль Sable). Если игрока двигает наш шаг с
     * повёрнутым хитбоксом - привязки быть не должно: привязанного игрока Sable сам поворачивает вместе с кораблём, а мы
     * поворачиваем его рамку - поворот складывался дважды, и на вращающейся постройке камеру крутило (видео автора 26.12).
     * В остальных случаях - как раньше, привязываем. На сервере (holdOnServer) привязка остаётся всегда.
     * Binding of the local player to a structure moved by its own mod (a Sable ship). If our step with the turned hitbox
     * moves the player, there must be no binding: Sable itself turns a bound player along with the ship, and we turn his
     * frame - the turn was added twice, and on a spinning structure the camera kept rotating (the author's video). In other
     * cases we bind as before. On the server (holdOnServer) the binding always stays.
     */
    private static void bindToStructure(Player p, ClimbState s, MovingSurface c) {
        if (c.collidesNatively() && turnsHitbox(s, c)) {
            c.releasePlayer(p);
        } else {
            c.holdPlayer(p);
        }
    }

    /**
     * Ехать вместе с движущейся структурой, к стене или потолку которой прилип игрок.
     * В конце прошлого тика мы запомнили точку игрока в локальных координатах структуры и в мире;
     * теперь смотрим, куда эта локальная точка переехала, и сдвигаем игрока на столько же,
     * а рамку (камеру) поворачиваем на тот же угол, на какой повернулась структура.
     * Так не важно, в каком порядке тикают игрок и структура, и собственная ходьба игрока не теряется.
     * На полу (рамка ровная, хитбокс вертикальный) игрока возит сам мод структуры.
     *
     * Ride together with the moving structure whose wall or ceiling the player is attached to. At the end of the last tick
     * we remembered the player's point in the structure's local coordinates and in the world; now we see where this local
     * point has moved and move the player by the same amount, and turn the frame (camera) by the same angle the structure
     * turned. This way the order in which the player and the structure tick does not matter, and the player's own walking is
     * not lost. On the floor (the frame is straight, the hitbox is vertical) the structure's mod itself carries the player.
     */
    public static void carryWithSurface(Player p, ClimbState s) {
        DeckJump.carry(p, s); // 26.12: прыжок с палубы корабля / a jump off a ship's deck
        s.carryPinned = false;
        s.carrierRotating = false;
        MovingSurface c = s.carrier;
        if (c == null) {
            return;
        }
        if (!c.isValid() || !s.attached || !physicsActive(p, s)) {
            s.carrier = null;
            s.carrierSaved = null;
            return;
        }
        if (!c.equals(s.carrierSaved) || s.carrierLocal == null || s.carrierOrient == null) {
            s.carrierFrameLocal = null;
            s.shipPointLocal = null; // только что прилип к ней: запоминать пока нечего / only just attached to it: nothing remembered yet
            return;
        }
        if (floorLeftToStructure(s)) {
            s.shipPointLocal = null; // на полу штука или корабль везёт игрока сама / on the floor the contraption / ship carries the player by itself
            return;
        }
        // Попросить мод структуры самого везти игрока (Sable: привязать к кораблю). Если получилось,
        // carriesNatively ниже станет true и наш перенос положения выключится - везёт сам Sable.
        // Ask the structure's mod to carry the player itself (Sable: bind to the ship). If it worked, carriesNatively below
        // becomes true and our position carry turns off - Sable itself carries.
        bindToStructure(p, s, c);
        // Ставим игрока ровно в запомненную точку структуры (по её новой позе), а не сдвигаем на разницу:
        // точка запоминается сразу после шага игрока (rememberCarrier), поэтому шаг не теряется, а если мод
        // структуры успел подвинуть игрока сам (Sable «tracking»), он уже стоит в этой точке и двойного переноса нет.
        // We put the player exactly at the remembered point of the structure (by its new pose) and do not shift him by the
        // difference: the point is remembered right after the player's step (rememberCarrier), so the step is not lost, and
        // if the structure's mod has already moved the player itself (Sable "tracking"), he already stands at this point and
        // there is no double carry.
        Vec3 move = c.toWorld(s.carrierLocal).subtract(anchor(p));
        boolean exact = true; // игрок встанет ровно в toWorld(carrierLocal) / the player will stand exactly at toWorld(carrierLocal)
        if (c.movesPlayerHorizontallyOnly(p)) {
            exact = false;
            // Sable moves a player touching the ship horizontally by itself; we add only the vertical part of the
            // ship's own displacement at the player's point (measured on a fixed ship point, not on the player)
            // Сдвиг берём у самого корабля (прошлая поза -> текущая) и добавляем один раз за тик игрока.
            // Раньше он мерился между нашими двумя вызовами переноса и выходил нулевым.
            Vec3 tickMove = c.lastTickMoveAt(anchor(p));
            double dy = 0.0;
            if (tickMove != null) {
                if (s.shipMoveTick != p.tickCount) {
                    s.shipMoveTick = p.tickCount;
                    dy = tickMove.y;
                }
            } else if (s.shipPointLocal != null && s.shipPointWorld != null) {
                dy = c.toWorld(s.shipPointLocal).subtract(s.shipPointWorld).y;
            }
            if (!Double.isFinite(dy) || Math.abs(dy) > 2.0) {
                dy = 0.0;
            }
            move = new Vec3(0.0, dy, 0.0);
            if (dy != 0.0 || s.debugCarry.isEmpty()) {
                s.debugCarry = String.format("carry: mod horizontal, ours vertical %.3f | ship tick move %s", dy,
                        tickMove == null ? "?" : String.format("%.3f, %.3f, %.3f", tickMove.x, tickMove.y, tickMove.z));
            }
        } else if (c.movesPlayerItself(p)) {
            exact = false;
            // мод самой постройки везёт этого игрока вместе с ней (Sable: tracking или просто касание корабля - внутри
            // собственного движения игрока), и наш перенос повёз бы его дважды; наш только поворот рамки
            // the structure's own mod moves this player with it (Sable: tracking, or simply touching the ship -
            // inside the player's own move), so moving him here too would carry him twice; only the frame rotation is ours
            move = Vec3.ZERO;
            s.debugCarry = "carry: by the mod itself";
        } else if (move.lengthSqr() > 1.0E-8 || s.debugCarry.isEmpty()) {
            s.debugCarry = String.format("carry %.3f", move.length());
        }
        // 18.12: порог был 2 блока за тик - у края лопасти быстрой мельницы (радиус ~4, 192 об/мин) путь за тик 3-4 блока,
        // и мод сам отпускал игрока как при «телепорте». 16 блоков: лопасть радиусом ~15 на 192 об/мин ещё держит.
        // the threshold was 2 blocks per tick - at the blade edge of a fast windmill (radius ~4, 192 rpm) the path per tick
        // is 3-4 blocks, and the mod itself let the player go as on a "teleport". 16 blocks: a blade of radius ~15 at 192
        // rpm still holds.
        if (!Double.isFinite(move.x) || !Double.isFinite(move.y) || !Double.isFinite(move.z) || move.lengthSqr() > 16.0 * 16.0) {
            s.carrier = null; // телепорт или сбой позы: не тащим игрока за собой / a teleport or a broken pose: do not drag the player along
            s.carrierSaved = null;
            return;
        }
        if (move.lengthSqr() > 1.0E-12) {
            p.setPos(p.position().add(move));
        }
        Quaternionf now = MovingSurfaces.orientation(c);
        if (now != null) {
            // 18.12: поворот берём не как «поза сейчас минус поза в прошлый перенос» (на мельнице это всегда давало
            // ноль - лог показал, что прошлая поза к этому моменту уже совпадала с текущей), а из рамки игрока,
            // запомненной в координатах структуры в конце прошлого тика: рамка должна стоять там же относительно структуры.
            // the turn is taken not as "the pose now minus the pose at the last carry" (on a windmill it always gave zero -
            // the log showed that by this moment the previous pose already matched the current one), but from the player's
            // frame remembered in the structure's coordinates at the end of the last tick: the frame must stand the same way
            // relative to the structure.
            Quaternionf rot;
            if (s.carrierFrameLocal != null) {
                Quaternionf want = now.mul(s.carrierFrameLocal, new Quaternionf()).normalize();
                rot = want.mul(new Quaternionf(s.frame).conjugate(), new Quaternionf());
            } else {
                rot = now.mul(new Quaternionf(s.carrierOrient).conjugate(), new Quaternionf());
            }
            if (Math.abs(rot.w) < 0.9999999F) {
                // вращается: как в 0.6.0 (проверено), точка пересчитывается из мира
                // spinning: as in 0.6.0 (tested), the point is recomputed from the world
                exact = false;
                s.carrierRotating = true;
                rot.normalize();
                s.frame.premul(rot).normalize();
                s.ruleUp = s.ruleUp == null ? null : rotate(rot, s.ruleUp);
                s.bodyTilt.premul(rot).mul(rot.conjugate(new Quaternionf())).normalize();
                Vec3 nOld = s.surfaceNormal;
                s.surfaceNormal = rotate(rot, s.surfaceNormal);
                // Хитбокс не поворачивается вместе со штукой (он всегда по осям мира): на наклонной поверхности
                // он касается её углом, и этот угол выпирает тем сильнее, чем сильнее наклон. Отодвинуть игрока
                // на изменение этого выпирания, иначе при повороте штуки угол хитбокса уходил бы внутрь неё.
                // The hitbox does not turn with the contraption (it is always along the world axes): on a tilted surface it
                // touches it with a corner, and this corner sticks out the more, the greater the tilt. Move the player by
                // the change of this protrusion, otherwise when the contraption turns the hitbox corner would go inside it.
                Vec3 nNew = s.surfaceNormal;
                double half = p.getBbWidth() * 0.5;
                double grow = half * ((Math.abs(nNew.x) + Math.abs(nNew.y) + Math.abs(nNew.z))
                        - (Math.abs(nOld.x) + Math.abs(nOld.y) + Math.abs(nOld.z)));
                if (Math.abs(grow) > 1.0E-9) {
                    p.setPos(p.position().add(nNew.scale(grow)));
                    exact = false;
                }
                if (s.lockedTarget != null) {
                    s.lockedTarget = rotate(rot, s.lockedTarget);
                }
                p.setDeltaMovement(rotate(rot, p.getDeltaMovement()));
            }
            s.carrierOrient = now;
        }
        // перенос уже сделан: запомнить новую точку, чтобы повторный вызов в этом же тике ничего не добавил.
        // 18.12: если игрок стоит ровно в toWorld(carrierLocal), точку НЕ пересчитываем из мира: перевод
        // мир -> штука -> мир у Create неточный (повороты через таблицу синусов Mth.sin), каждый такой круг
        // сдвигал точку на доли миллиметра, и за секунды игрок сползал и проваливался в штуку.
        // the carry is done: remember the new point so that a repeated call in the same tick adds nothing. If the player
        // stands exactly at toWorld(carrierLocal), the point is NOT recomputed from the world: the conversion world ->
        // contraption -> world is inexact in Create (turns through the sine table Mth.sin), each such round trip shifted the
        // point by fractions of a millimetre, and within seconds the player slid and sank into the contraption.
        if (!exact) {
            s.carrierLocal = c.toLocal(anchor(p));
        }
        s.carryPinned = exact;
        s.carrierWorld = anchor(p);
        s.shipPointLocal = s.carrierLocal;
        s.shipPointWorld = s.carrierWorld;
    }

    /**
     * Конец тика: запомнить, где игрок относительно структуры, к которой прилип (для переноса в следующем тике),
     * и сообщить миксину совместимости, что этого игрока возим мы.
     * End of the tick: remember where the player is relative to the structure he is attached to (for the carry in the next
     * tick), and tell the compatibility mixin that we carry this player.
     */
    static void rememberCarrier(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        boolean ours = c != null && !floorLeftToStructure(s);
        if (c == null) {
            s.carrierSaved = null;
        } else {
            Vec3 a = anchor(p);
            if (s.carrierPreValid && s.carrierWorld != null) {
                // F3: весь шаг за тик = то, что сделал move(), + то, что случилось вне move() (другие моды, наши поправки
                // позы)
                // F3: whole step this tick = what move() did + what happened outside move() (other mods, our pose fixes)
                Vec3 total = a.subtract(s.carrierWorld);
                Vec3 other = total.subtract(s.debugMoved);
                Vec3 n = s.surfaceNormal;
                s.debugStep = String.format("step: asked %.3f | moved %.3f | outside move %.3f (along surface %.3f, off %.3f)",
                        s.debugAsked.length(), s.debugMoved.length(), other.length(),
                        other.subtract(n.scale(other.dot(n))).length(), other.dot(n));
            }
            if (s.carrierPreValid && c.equals(s.carrierSaved) && s.carrierLocal != null && s.carrierWorld != null) {
                // к точке на структуре перед шагом добавляем только собственный шаг игрока: если структура сдвинулась
                // прямо во время тика (между началом и концом тика игрока), её сдвиг не теряется
                // only the player's own step is added to the point on the structure before the step: if the structure moved
                // right during the tick (between the start and the end of the player's tick), its shift is not lost
                Vec3 step = a.subtract(s.carrierWorld);
                if (ours && s.attached && idleOnSurface(p, s, c)) {
                    // 18.12: стоящий без движения игрок медленно сползал по наклонённой штуке и сам перекатывался
                    // через ребро. Прижатие к поверхности (stick) и выталкивание Create идут чуть по разным осям,
                    // и каждый тик оставался крошечный сдвиг вдоль поверхности. Стоя на месте, сдвиг вдоль
                    // поверхности не принимаем: игрок держится своей точки на штуке (по нормали - как было).
                    // a player standing still slowly slid along a tilted contraption and rolled over the edge by himself.
                    // Pressing to the surface (stick) and Create's pushing out go along slightly different axes, and every
                    // tick a tiny shift along the surface remained. When standing still, a shift along the surface is not
                    // accepted: the player holds his point on the contraption (along the normal - as it was).
                    Vec3 n = s.surfaceNormal;
                    Vec3 drift = step.subtract(n.scale(step.dot(n)));
                    if (drift.lengthSqr() > 1.0E-12) {
                        p.setPos(p.position().subtract(drift));
                        step = step.subtract(drift);
                        a = anchor(p);
                        Vec3 v = p.getDeltaMovement();
                        p.setDeltaMovement(n.scale(v.dot(n)));
                        s.debugStep = s.debugStep + String.format(" | idle: held %.4f", drift.length());
                    }
                }
                s.carrierLocal = s.carrierLocal.add(c.dirToLocal(step));
            } else {
                s.carrierLocal = c.toLocal(a);
                s.carrierOrient = MovingSurfaces.orientation(c);
            }
            s.carrierWorld = a;
            if (s.carrierOrient == null) {
                s.carrierOrient = MovingSurfaces.orientation(c);
            }
            s.carrierSaved = c;
        }
        s.carrierPreValid = false;
        if (ours && s.attached) {
            // Sable мог сбросить привязку за тик: привязать снова до следующего
            // Sable could have reset it during the tick: attach again before the next one
            bindToStructure(p, s, c);
        }
        if (ours) {
            carriedPlayer = p;
            carriedBy = c.owner();
        } else if (carriedPlayer == p) {
            carriedPlayer = null;
            carriedBy = null;
        }
    }

    /**
     * 18.12: игрок, которого возим по штуке Create (повёрнутый хитбокс), мог стоять ногами в её блоках на 0.1-0.3
     * (лог: зазор до поверхности всё время отрицательный, модель «проваливается» на 0.1-0.2 блока). Выталкивать его
     * некому: столкновения Create для него выключены (их заменяет наша обрезка движения), а обрезка только не пускает
     * глубже. Выдвинуть игрока по нормали выбранной поверхности на глубину погружения (не больше 0.1 за тик).
     * 20.12: при /climb на штуке Create эту работу делает шаг по штуке (pushOutLocal), и здесь выходим сразу.
     * Остаётся для своей гравитации без /climb (игрок стоит на штуке с повёрнутым «низом») и как запасной путь,
     * пока сторона штуки ещё не запомнена. Не удалять.
     *
     * A player carried on a Create contraption (the turned hitbox) could stand with his feet 0.1-0.3 inside its blocks (log:
     * the gap to the surface is always negative, the model "sinks" by 0.1-0.2 of a block). There is nobody to push him out:
     * Create's collisions are off for him (our movement clipping replaces them), and clipping only does not let him deeper.
     * Move the player out along the normal of the chosen surface by the depth (at most 0.1 per tick). With /climb on a
     * Create contraption the contraption step does this work (pushOutLocal), and here we return at once. It remains for own
     * gravity without /climb (the player stands on a contraption with a turned "down") and as a fallback while the
     * contraption's side is not remembered yet. Do not delete.
     */
    private static void pushOutOfCarrier(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        if (c == null || !s.attached || s.movingGraceTicks > 0 || !turnsHitbox(s, c) || s.carrierNormal == null
                || !Double.isFinite(s.carrierGap)) {
            return;
        }
        if (s.enabled && s.alignedAxis != null && c.equals(s.alignedFor) && c.equals(s.carrierNormalFor)) {
            // 19.12: выталкивает шаг по штуке (pushOutLocal) - по запомненной стороне и сразу на всю глубину
            // the contraption step pushes out (pushOutLocal) - by the remembered side and at once by the whole depth
            return;
        }
        double depth = -s.carrierGap;
        if (depth < 0.003 || depth > 0.6) {
            // касание - норма; глубже 0.6 - это не погружение, а неверный кандидат (не трогаем)
            // touching is normal; deeper than 0.6 is not sinking but a wrong candidate (not touched)
            return;
        }
        // 18.12: мягче (до 0.1 за тик - на углах столба 0.25 давали рывки) и по оси грани повёрнутого хитбокса,
        // а не по диагонали ребра
        // softer (up to 0.1 per tick - at the corners of a column 0.25 gave jerks) and along the face axis of the turned
        // hitbox, not along the diagonal of an edge
        Vec3 dir = s.carrierNormal;
        if (s.alignedAxis != null && c.equals(s.alignedFor)) {
            Vec3 a = c.dirToWorld(axisVec(s.alignedAxis));
            // только если глубина мерилась по этой же грани (иначе, например во внутреннем углу, толкали бы не туда
            // и игрока бы уносило с пола каждый тик)
            // only if the depth was measured by the same face (otherwise, for example in an inner corner, we would push the
            // wrong way and the player would be carried off the floor every tick)
            if (a.lengthSqr() > 1.0E-8 && a.normalize().dot(s.carrierNormal) > 0.7) {
                dir = a.normalize();
            }
        }
        double step = Math.min(depth, 0.1);
        p.setPos(p.position().add(dir.scale(step)));
        s.debugInfo = s.debugInfo + String.format(" | pushed out %.3f", step);
    }

    /**
     * 21.12 (стык): ванильные столкновения прилипшего при /climb игрока (миксин в Entity.collectColliders). У стыка
     * наклонной ленты убрать её ступеньки - вместо них плита (MovingSurfaces.clipJoint), а соседнюю ленту продолжить
     * до угла с плитой. Иначе ваниль упирала бы в ступеньку раньше, чем игрок коснётся плиты. На сервере ступеньки
     * тоже убираем (он повторяет движение клиента и мог бы вернуть игрока назад). null - ничего не менять.
     * Joint: vanilla collisions of a player attached with /climb (mixin into Entity.collectColliders). At a sloped belt's
     * joint remove its steps - the slab is there instead (MovingSurfaces.clipJoint), and continue the neighbouring belt up
     * to the corner with the slab. Otherwise vanilla would stop at a step before the player touches the slab. On the server
     * the steps are removed too (it repeats the client's movement and could return the player back). null - change nothing.
     */
    public static List<net.minecraft.world.phys.shapes.VoxelShape> filterColliders(Player p, AABB area,
                                                                                   List<net.minecraft.world.phys.shapes.VoxelShape> list) {
        if (!MovingSurfaces.any()) {
            return null;
        }
        ClimbState s = state(p);
        if (!s.enabled || !s.attached || !physicsActive(p, s)) {
            return null;
        }
        List<MovingSurface> repl = MovingSurfaces.replacing(p, area);
        Vec3 foot = anchor(p);
        repl.removeIf(r -> !r.nearJoint(foot));
        if (repl.isEmpty()) {
            return null;
        }
        List<net.minecraft.world.phys.shapes.VoxelShape> out = new ArrayList<>(list.size() + 2);
        for (net.minecraft.world.phys.shapes.VoxelShape shape : list) {
            if (shape.isEmpty()) {
                continue;
            }
            BlockPos pos = BlockPos.containing(shape.bounds().getCenter());
            boolean replaced = false;
            for (MovingSurface r : repl) {
                replaced |= r.replacesWorldBlock(pos);
            }
            if (!replaced) {
                out.add(shape);
            }
        }
        if (p.level().isClientSide) {
            for (MovingSurface r : repl) {
                r.collectJointBoxes(bb -> {
                    if (bb.intersects(area)) {
                        out.add(net.minecraft.world.phys.shapes.Shapes.create(bb));
                    }
                });
            }
        }
        return out;
    }

    /**
     * 21.12 (стык): свой игрок держится за блоки мира при /climb - его движение обрезать о наклонную плиту у стыка.
     * Joint: the local player holds on to world blocks with /climb - clip his movement against the sloped slab at the joint.
     */
    public static boolean clipsJoint(Player p) {
        if (!p.level().isClientSide || !p.isLocalPlayer() || !MovingSurfaces.any()) {
            return false;
        }
        ClimbState s = state(p);
        return s.enabled && s.attached && s.carrier == null && physicsActive(p, s);
    }

    /**
     * 21.12: на сколько игрока в этом тике провезла сама поверхность-«штука» (наклонная лента), в мире.
     * How far in this tick the surface "contraption" itself (a sloped belt) carried the player, in the world.
     * 26.12: на корабле Sable - всё, кроме собственного шага игрока (ownStep): корабль летел, а ноги у стоящего игрока бежали.
     * On a Sable ship - everything except the player's own step (ownStep): the ship flew, and a standing player's legs ran.
     */
    static Vec3 rideThisTick(Player p, ClimbState s) {
        if (s.ownStepTick == p.tickCount && s.ownStep != null) {
            return p.position().subtract(p.xo, p.yo, p.zo).subtract(s.ownStep);
        }
        return s.carrierRideTick == p.tickCount ? s.carrierRide : Vec3.ZERO;
    }

    /**
     * 21.12 (5): общее движение игрока за тик: ходьба (dir - единичное направление клавиш или null) и ход ленты ride.
     * Установившаяся скорость ходьбы - ускорение / (1 - трение 0.546). null - не идёт и не едет.
     * The player's total movement per tick: walking (dir - the unit direction of the keys or null) and the belt's run ride.
     * The steady walking speed is acceleration / (1 - friction 0.546). null - neither walks nor rides.
     */
    private static Vec3 netMove(Player p, Vec3 dir, Vec3 ride) {
        boolean rides = ride.lengthSqr() > 1.0E-10;
        if (dir == null) {
            return rides ? ride : null;
        }
        Vec3 walk = dir.scale(p.getSpeed() / (1.0 - 0.546));
        return rides ? walk.add(ride) : walk;
    }

    /**
     * 21.12 (3): наклонная лента c везла бы игрока в поверхность с нормалью n (обратно в угол)?
     * Would the sloped belt c carry the player into the surface with the normal n (back into the corner)?
     */
    private static boolean movesInto(Player p, Candidate c, Vec3 n) {
        if (c.surface == null || !c.surface.replacesWorldBlocks()) {
            return false;
        }
        Vec3 m = c.surface.surfaceMotion(p, c.surface.toLocal(c.point), c.surface.dirToLocal(c.normal));
        return m != null && c.surface.dirToWorld(m).normalize().dot(n) < -0.1;
    }

    /**
     * 26.12: other - это то, вместо чьих блоков стоит плита slab: мир (null) или её корабль (MovingSurface.host).
     * other is what the slab stands in place of: the world (null) or its ship (MovingSurface.host).
     */
    private static boolean isBase(MovingSurface slab, MovingSurface other) {
        return java.util.Objects.equals(slab.host(), other);
    }

    /**
     * 20.12 (7): грань кандидата - у блока, который сам двигает игрока (лента и т.п., SurfaceMotions)?
     * Does the candidate's face belong to a block that moves the player itself (a belt and the like, SurfaceMotions)?
     */
    private static boolean movesPlayer(Player p, Candidate c) {
        if (c.surface != null) {
            // 21.12: наклонная лента (плита) тоже везёт
            // a sloped belt (slab) carries too
            // 26.12: и лента на корабле - для остальных построек surfaceMotion отвечает null
            // and a belt on a ship - for other structures surfaceMotion answers null
            return c.surface.surfaceMotion(p, c.surface.toLocal(c.point), c.surface.dirToLocal(c.normal)) != null;
        }
        if (!SurfaceMotions.any()) {
            return false;
        }
        BlockPos pos = MovingSurfaces.realBlock(p, BlockPos.containing(c.box.getCenter()));
        return pos != null && SurfaceMotions.motionAt(p, pos, p.level().getBlockState(pos), c.normal) != null;
    }

    /**
     * 29.12: игрок ухватился - забыть скорость, которую другой мод хранит с прошлой постройки. Ставит аддон (InheritedSpeed: Sable).
     * The player has grabbed a surface - forget the speed another mod keeps from the previous structure. Set by the addon
     * (InheritedSpeed: Sable).
     */
    public static volatile java.util.function.Consumer<Player> dropInherited = p -> {};

    /**
     * 20.12: блок, к которому прилип игрок, сам его двигает (лента Create и т.п., SurfaceMotions) - сдвинуть игрока
     * вдоль поверхности. Только при /climb и на обычных блоках (не на движущейся постройке). Блок ищем за гранью:
     * от центра кубика у ног против нормали чуть дальше края кубика (лента ниже целого блока - вторая попытка глубже).
     * Через ребро ленты игрок перекатывается обычным лазанием, а на новой грани лента везёт уже в свою сторону.
     * The block the player is attached to moves him itself (a Create belt and the like, SurfaceMotions) - shift the player
     * along the surface. Only with /climb and on ordinary blocks (not on a moving structure). The block is searched for
     * behind the face: from the foot cube centre against the normal slightly beyond the cube's edge (a belt is lower than a
     * full block - a second, deeper attempt). Over a belt's edge the player rolls by ordinary climbing, and on the new face
     * the belt already carries in its own direction.
     */
    private static void rideSurface(Player p, ClimbState s) {
        s.rideMove = Vec3.ZERO;
        if (!s.enabled || !s.attached || s.carrier != null || !SurfaceMotions.any() || p.isShiftKeyDown()) {
            s.ridePos = null;
            return;
        }
        AABB cube = footCube(p);
        Vec3 centre = cube.getCenter();
        Vec3 n = s.surfaceNormal;
        double half = cube.getXsize() * 0.5;
        Vec3 m = null;
        BlockPos used = null;
        for (double depth : new double[] {half + 0.2, half + 0.6}) {
            // 21.12: блок наклонной ленты под нами - это продолжение соседней ленты (стык) или вообще не наша опора
            // the block of a sloped belt under us is a continuation of the neighbouring belt (a joint) or not our support at
            // all
            BlockPos pos = MovingSurfaces.realBlock(p, BlockPos.containing(centre.subtract(n.scale(depth))));
            if (pos == null) {
                continue;
            }
            m = SurfaceMotions.motionAt(p, pos, p.level().getBlockState(pos), n);
            if (m != null) {
                used = pos;
                break;
            }
        }
        if (m == null) {
            // 20.12 (4): у наклонной ленты (ступеньки) точки поиска иногда попадают в воздух - перебрать все блоки,
            // которых касается кубик у ног (с запасом 0.3), и взять ближайшую ленту
            // for a sloped belt (steps) the search points sometimes get into the air - go through all blocks the foot cube
            // touches (with an allowance of 0.3) and take the nearest belt
            AABB near = cube.inflate(0.3);
            double best = Double.MAX_VALUE;
            List<MovingSurface> repl = MovingSurfaces.replacing(p, near);
            for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(near.minX, near.minY, near.minZ),
                    BlockPos.containing(near.maxX, near.maxY, near.maxZ))) {
                boolean replaced = false;
                for (MovingSurface r : repl) {
                    replaced |= r.replacesWorldBlock(pos);
                }
                if (replaced) {
                    // 21.12: наклонная лента везёт только того, кто стоит на ней самой
                    // a sloped belt carries only the one who stands on it
                    continue;
                }
                Vec3 mm = SurfaceMotions.motionAt(p, pos, p.level().getBlockState(pos), n);
                if (mm != null) {
                    double d = Vec3.atCenterOf(pos).distanceToSqr(centre);
                    if (d < best) {
                        best = d;
                        m = mm;
                        used = pos.immutable();
                    }
                }
            }
        }
        if (m == null && s.ridePos != null && Vec3.atCenterOf(s.ridePos).distanceTo(centre) < half + 1.0) {
            // 20.12 (2): на ребре (нормаль по диагонали) точка поиска уходит в воздух - продолжаем брать ход
            // у последнего блока, пока он рядом: игрок огибает ребро и попадает на следующую грань
            // on an edge (a diagonal normal) the search point goes into the air - keep taking the run from the last block
            // while it is near: the player goes around the edge and gets to the next face
            m = SurfaceMotions.motionAt(p, s.ridePos, p.level().getBlockState(s.ridePos), n);
            used = m != null ? s.ridePos : null;
        }
        s.ridePos = used;
        if (m == null) {
            return;
        }
        double into = m.dot(n);
        if (into < 0.0) {
            // в поверхность не тянем; от неё (вверх по наклонной ленте) - можно
            // do not pull into the surface; away from it (up a sloped belt) is allowed
            m = m.subtract(n.scale(into));
        }
        int rideSteps = rideSteps(m.length());
        if (m.lengthSqr() > 1.0E-10) {
            // 20.12 (6): игрок прилип - он «на земле». Ванильное движение пересчитывает это заново и при сдвиге вбок
            // (без движения вниз) решало «в воздухе»: с ленты нельзя было прыгнуть, на полу не работал шаг вверх,
            // а на наклонной ленте ванильная ходьба включала падение (подёргивание).
            // the player is attached - he is "on ground". Vanilla movement recomputes this and on a sideways shift (without
            // moving down) decided "in the air": it was impossible to jump off a belt, stepping up did not work on the
            // floor, and on a sloped belt vanilla walking turned falling on (twitching).
            p.setOnGround(true);
            if (s.carrierRideTick == p.tickCount) {
                // 21.12 (стык): в этом тике уже провезла наклонная лента - второй раз не сдвигаем
                // joint: a sloped belt has already carried in this tick - do not shift a second time
                s.rideMove = m;
                return;
            }
            // ступенька на пути (стык двух лент): на стене и потолке - тот же шаг через уступ, что и у ходьбы
            // 21.12 (3): быстрая лента за тик везёт на полблока - на коротком торце одним прыжком пролетали мимо угла и
            // отлипали. Везём маленькими шагами: после каждого заново находим поверхность и направление хода.
            // a step on the way (a joint of two belts): on walls and ceilings - the same step over a ledge as in walking; a
            // fast belt carries by half a block per tick - on a short end one jump flew past the corner and the player came
            // off. We carry in small steps: after each one the surface and the direction of the run are found again.
            double full = m.length();
            for (int i = 0; i < rideSteps; i++) {
                Vec3 part = m.scale(1.0 / rideSteps);
                if (i > 0) {
                    Candidate near = nearestWorld(p, n);
                    if (near == null) {
                        break;
                    }
                    BlockPos at = MovingSurfaces.realBlock(p, BlockPos.containing(near.box.getCenter()));
                    Vec3 mm = at == null ? null : SurfaceMotions.motionAt(p, at, p.level().getBlockState(at), near.normal);
                    if (mm == null) {
                        mm = SurfaceMotions.motionAt(p, used, p.level().getBlockState(used), near.normal);
                    }
                    if (mm == null) {
                        break;
                    }
                    n = near.normal;
                    double in = mm.dot(n);
                    m = in < 0.0 ? mm.subtract(n.scale(in)) : mm;
                    part = m.scale(1.0 / rideSteps);
                    if (!isFace(n)) {
                        part = part.subtract(n.scale(part.lengthSqr() / (2.0 * near.dist))); // по дуге вокруг ребра / along an arc around the edge
                    }
                }
                Vec3 from = p.position();
                if (!(isFace(n) && tryLocalStep(p, part, n))) {
                    p.move(net.minecraft.world.entity.MoverType.SELF, part);
                }
                if (p.position().distanceToSqr(from) < 1.0E-8) {
                    break; // упёрлись / ran into something
                }
            }
            s.surfaceNormal = n;
            p.setOnGround(true);
            s.rideMove = m;
            s.debugInfo = s.debugInfo + String.format(" | surface moves us %.3f", full);
        }
    }

    /**
     * 21.12 (3): на сколько шагов делить ход ленты за тик (шаг не длиннее 0.1).
     * Into how many steps to divide the belt's run per tick (a step is no longer than 0.1).
     */
    private static int rideSteps(double length) {
        return Mth.clamp(Mth.ceil(length / 0.1 - 1.0E-6), 1, 10);
    }

    /**
     * 21.12 (3): ближайшая к кубику у ног поверхность из блоков мира; из равных - ближе к нормали n. null - рядом нет.
     * The surface of world blocks nearest to the foot cube; of equal ones - the one closer to the normal n. null - none
     * nearby.
     */
    private static Candidate nearestWorld(Player p, Vec3 n) {
        AABB cube = footCube(p);
        Vec3 c = cube.getCenter();
        Candidate[] best = {null};
        SurfaceProbe.VANILLA.collect(p, cube.inflate(Settings.detachGap()), bb -> {
            Vec3 q = new Vec3(Mth.clamp(c.x, bb.minX, bb.maxX), Mth.clamp(c.y, bb.minY, bb.maxY), Mth.clamp(c.z, bb.minZ, bb.maxZ));
            Vec3 d = c.subtract(q);
            double len = d.length();
            if (len < 1.0E-7) {
                return;
            }
            Vec3 nn = d.scale(1.0 / len);
            Candidate b = best[0];
            if (b == null || len < b.dist - 0.002 || (len < b.dist + 0.002 && nn.dot(n) > b.normal.dot(n))) {
                best[0] = new Candidate(0.0, len, nn, bb, q, isFace(nn), null);
            }
        });
        return best[0];
    }

    /**
     * 19.12: конец тика - запомнить, на какой стороне штуки Create стоит игрок (нормаль грани в её координатах).
     * Обновляем, только пока игрок касается грани без погружения (или ещё ничего не помним): если ноги уже в блоках,
     * найденная грань может оказаться обратной стороной тонкого паруса.
     * End of the tick - remember on which side of a Create contraption the player stands (the face normal in its
     * coordinates). Updated only while the player touches the face without sinking in (or nothing is remembered yet): if the
     * feet are already inside blocks, the face found may turn out to be the back side of a thin sail.
     */
    private static void rememberCarrierSide(ClimbState s) {
        MovingSurface c = s.carrier;
        if (c == null || !s.attached || !turnsHitbox(s, c)) {
            s.carrierNormalLocal = null;
            s.carrierNormalFor = null;
            return;
        }
        if (s.movingGraceTicks > 0 || s.carrierNormal == null) {
            // поверхность на миг потерялась (держимся прежней грани) - сторону не трогаем
            // the surface is lost for a moment (holding the previous face) - the side is not touched
            return;
        }
        // 19.12 (2): нормаль - свежая, только что найденная поиском поверхности (carrierNormal, в той же позе штуки),
        // а не surfaceNormal: тот на быстрой штуке мог устареть на долю оборота, и сторона/ось хитбокса «прыгали»
        // the normal is fresh, just found by the surface search (carrierNormal, in the same pose of the contraption), and
        // not surfaceNormal: on a fast contraption that one could be outdated by a fraction of a turn, and the side/hitbox
        // axis "jumped"
        Vec3 nl = c.dirToLocal(s.carrierNormal);
        double len = nl.length();
        if (len < 1.0E-6 || !Double.isFinite(len)) {
            return;
        }
        nl = nl.scale(1.0 / len);
        boolean fresh = !c.equals(s.carrierNormalFor) || s.carrierNormalLocal == null;
        boolean clean = Double.isFinite(s.carrierGap) && s.carrierGap >= -0.02;
        // не обратная сторона: перекат через ребро (сторона меняется постепенно) - принимаем и с погружением
        // not the back side: a roll over an edge (the side changes gradually) - accepted even when sunk in
        boolean notOpposite = !fresh && nl.dot(s.carrierNormalLocal) > -0.3;
        if (fresh || clean || notOpposite) {
            s.carrierNormalLocal = nl;
            s.carrierNormalFor = c;
        }
    }

    /**
     * 19.12: начало шага по штуке Create - если кубик у ног залез в её блоки, сразу выдвинуть его по запомненной
     * стороне (carrierNormalLocal) ровно на глубину погружения. Проверка простая, «коробка против коробки» в координатах
     * штуки, где её блоки стоят ровно. Раньше выталкивание шло по 0.1 за тик, а прижатие каждый тик вдавливало на те же
     * 0.1 (ванильная проверка не останавливает коробку, которая уже внутри блока), и игрок так и стоял в блоках.
     * На ребре (сторона не по оси штуки) не трогаем. Глубже 0.9 - не погружение, а ошибка (не трогаем).
     * Возвращает true, если выдвинули.
     *
     * Start of a step on a Create contraption - if the foot cube got into its blocks, move it out at once along the
     * remembered side (carrierNormalLocal) by exactly the depth. The check is simple, "box against box" in the contraption's
     * coordinates where its blocks stand straight. Before, pushing out went by 0.1 per tick, and pressing pushed in by the
     * same 0.1 every tick (the vanilla check does not stop a box that is already inside a block), so the player just stood
     * inside blocks. On an edge (the side is not along a contraption axis) nothing is done. Deeper than 0.9 is not sinking
     * but an error (not touched). Returns true if moved out.
     */
    private static boolean pushOutLocal(Player p, ClimbState s, MovingSurface c) {
        Vec3 n = s.carrierNormalLocal;
        if (n == null || !c.equals(s.carrierNormalFor)) {
            return false;
        }
        Direction side = Direction.getNearest(n.x, n.y, n.z);
        Vec3 sv = axisVec(side);
        if (sv.dot(n) < 0.9) {
            return false;
        }
        Direction.Axis ax = side.getAxis();
        boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        double h = p.getBbWidth() * 0.5;
        Vec3 cl = c.toLocal(anchor(p));
        AABB cube = new AABB(cl.x - h, cl.y - h, cl.z - h, cl.x + h, cl.y + h, cl.z + h).deflate(1.0E-7);
        double total = 0.0;
        for (int iter = 0; iter < 4; iter++) {
            AABB test = cube.move(sv.scale(total));
            double[] need = {0.0};
            c.collectLocalBoxes(test, bb -> {
                if (!bb.intersects(test)) {
                    return;
                }
                double d = positive ? bb.max(ax) - test.min(ax) : test.max(ax) - bb.min(ax);
                if (d > need[0]) {
                    need[0] = d;
                }
            });
            if (need[0] < 1.0E-6) {
                break;
            }
            total += need[0];
            if (total > 0.9) {
                return false;
            }
        }
        if (total < 0.003) {
            return false;
        }
        Vec3 shift = c.dirToWorld(sv.scale(total + 1.0E-5));
        p.setPos(p.position().add(shift));
        // debugInfo обнуляется позже, в probe
        // debugInfo is reset later, in probe
        s.debugCarry = s.debugCarry + String.format(" | out of blocks %.3f", total);
        return true;
    }

    /**
     * 18.12: структура может повернуться и между началом и концом тика игрока (лог мельницы: в начале тика
     * поворот всегда 0, а игрок при этом описывает круг). Повернуть рамку, нормаль и скорость на поворот
     * структуры с момента переноса в начале тика, иначе рамка только догоняла бы палубу с отставанием.
     * A structure may turn between the start and the end of the player's tick too (windmill log: at the start of the tick
     * the turn is always 0, while the player goes in a circle). Turn the frame, the normal and the speed by the structure's
     * turn since the carry at the start of the tick, otherwise the frame would only catch up with the deck, lagging behind.
     */
    private static void followCarrierTurnMidTick(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        if (c == null || !s.attached || s.carrierOrient == null || !c.equals(s.carrierSaved) || !c.isValid()) {
            return;
        }
        Quaternionf now = MovingSurfaces.orientation(c);
        if (now == null) {
            return;
        }
        Quaternionf rot = now.mul(new Quaternionf(s.carrierOrient).conjugate(), new Quaternionf());
        if (Math.abs(rot.w) < 0.9999999F) {
            rot.normalize();
            s.frame.premul(rot).normalize();
            s.ruleUp = s.ruleUp == null ? null : rotate(rot, s.ruleUp);
            s.bodyTilt.premul(rot).mul(rot.conjugate(new Quaternionf())).normalize();
            s.surfaceNormal = rotate(rot, s.surfaceNormal);
            if (s.lockedTarget != null) {
                s.lockedTarget = rotate(rot, s.lockedTarget);
            }
            p.setDeltaMovement(rotate(rot, p.getDeltaMovement()));
            s.carrierRotating = true;
        }
        s.carrierOrient = now;
    }

    /**
     * Игрок стоит на поверхности структуры и никуда не идёт: несколько тиков нет ввода движения и не прыгает.
     * The player stands on a structure's surface and is not going anywhere: no movement input for several ticks and no jump.
     */
    private static boolean idleOnSurface(Player p, ClimbState s, MovingSurface c) {
        // по скорости судить нельзя: Create гасит у прижатия к наклонной палубе только вертикальную часть
        // по миру, и остаток - скорость вниз по склону - и есть то сползание. Поэтому «стоит» = не жмёт
        // клавиши движения уже несколько тиков (после отпускания короткий накат доезжает).
        // the speed cannot be used to judge: of the pressing to a tilted deck Create cancels only the world's vertical part,
        // and the rest - a speed down the slope - is that very sliding. So "stands" = has not pressed the movement keys for
        // several ticks (after releasing them the short glide finishes).
        boolean input = Math.abs(p.xxa) > 1.0E-3F || Math.abs(p.zza) > 1.0E-3F;
        s.idleTicks = input ? 0 : Math.min(s.idleTicks + 1, 1000);
        // и на ребре тоже держим: стоя на месте, сам по себе игрок через ребро перекатываться не должен
        // (автор: «на углах прям заметно»). Не держим, только когда поверхность потерялась (movingGraceTicks).
        // held on an edge too: standing still, the player must not roll over an edge by himself (the author noticed it at
        // corners). Not held only when the surface is lost (movingGraceTicks).
        if (s.worldPushTick == p.tickCount) {
            // 19.12 (4): в этом тике выталкивали из блоков мира - это не сползание, не откатываем
            // pushed out of world blocks in this tick - it is not sliding, do not roll it back
            return false;
        }
        if (s.knockTicks > 0) {
            s.knockTicks--;
            // 21.12: ударили - сдвиг вдоль поверхности настоящий, не откатываем
            // was hit - the shift along the surface is real, do not roll it back
            return false;
        }
        if (s.carrierRideTick == p.tickCount) {
            // 21.12: везёт сама поверхность (наклонная лента) - это не сползание, не откатываем
            // the surface itself carries (a sloped belt) - it is not sliding, do not roll it back
            return false;
        }
        return s.idleTicks >= 4 && !s.carrierRotating && s.jumpCooldown == 0 && s.movingGraceTicks == 0 && Double.isFinite(s.surfaceNormal.x);
    }

    /**
     * Повернуть вектор кватернионом.
     * Turn a vector by a quaternion.
     */
    private static Vec3 rotate(Quaternionf q, Vec3 v) {
        Vector3f r = q.transform(new Vector3f((float) v.x, (float) v.y, (float) v.z));
        return new Vec3(r.x, r.y, r.z);
    }

    /**
     * Сохранить кандидатов для отладочной отрисовки F3+B.
     * Save the candidates for the F3+B debug drawing.
     */
    private static void fillDebug(ClimbState s, List<Candidate> candidates, Candidate chosen, Vec3 locked) {
        for (Candidate c : candidates) {
            int kind = 0;
            if (c == chosen) {
                kind = 2;
            } else if (locked != null && c.normal.dot(locked) > 0.95 && c.gap < 0.1) {
                kind = 3;
            } else if (c.gap < Settings.attachGap()) {
                kind = 1;
            }
            s.debugEntries.add(new ClimbState.DebugEntry(c.point, c.normal, c.gap, kind));
        }
    }

    /**
     * Нормаль настоящей грани блока всегда направлена строго вдоль оси.
     * Диагональные нормали - это рёбра и углы (в том числе «ложные» рёбра на стыках блоков).
     * The normal of a real block face always points exactly along an axis. Diagonal normals are edges and corners (including
     * "false" edges at block joints).
     */
    private static boolean isFace(Vec3 n) {
        return Math.max(Math.abs(n.x), Math.max(Math.abs(n.y), Math.abs(n.z))) > 0.9999;
    }

    /**
     * Можно ли перешагнуть низкое препятствие: оно не выше шага И над ним есть место
     * (поднимаем хитбокс на высоту препятствия и пробуем сдвинуть вперёд). Потолок со стены
     * перешагнуть нельзя (он продолжается), уступ капельника или полублок - можно.
     * Whether a low obstacle can be stepped over: it is not higher than the step AND there is room above it (lift the hitbox
     * by the obstacle's height and try to move it forward). A ceiling cannot be stepped over from a wall (it goes on), a
     * dripstone ledge or a slab can.
     */
    private static boolean canStepOver(Player p, AABB box, Vec3 standAxis, double height, double stepHeight, Vec3 intent) {
        if (height > stepHeight + 1.0E-3) {
            return false;
        }
        Level level = p.level();
        double want = Math.max(height, 0.0) + 0.02;
        Vec3 lift = Entity.collideBoundingBox(p, standAxis.scale(want), box, level, List.of());
        if (lift.length() < want - 1.0E-4) {
            return false; // поднять некуда / no room to lift
        }
        Vec3 forward = intent.subtract(standAxis.scale(intent.dot(standAxis)));
        if (forward.lengthSqr() < 1.0E-6) {
            return false;
        }
        Vec3 move = forward.normalize().scale(0.2);
        Vec3 side = Entity.collideBoundingBox(p, move, box.move(lift), level, List.of());
        return side.distanceToSqr(move) < 1.0E-6;
    }

    /**
     * Насколько препятствие возвышается над плоскостью ног вдоль оси axis.
     * How far an obstacle rises above the plane of the feet along axis.
     */
    private static double heightAlong(AABB obstacle, AABB box, Vec3 axis) {
        if (axis.y > 0.5) {
            return obstacle.maxY - box.minY;
        } else if (axis.y < -0.5) {
            return box.maxY - obstacle.minY;
        } else if (axis.x > 0.5) {
            return obstacle.maxX - box.minX;
        } else if (axis.x < -0.5) {
            return box.maxX - obstacle.minX;
        } else if (axis.z > 0.5) {
            return obstacle.maxZ - box.minZ;
        } else {
            return box.maxZ - obstacle.minZ;
        }
    }

    /**
     * Ближайшая к n ось (как вектор).
     * The axis closest to n (as a vector).
     */
    private static Vec3 nearestAxis(Vec3 n) {
        double ax = Math.abs(n.x), ay = Math.abs(n.y), az = Math.abs(n.z);
        if (ay >= ax && ay >= az) {
            return new Vec3(0.0, Math.signum(n.y), 0.0);
        }
        if (ax >= az) {
            return new Vec3(Math.signum(n.x), 0.0, 0.0);
        }
        return new Vec3(0.0, 0.0, Math.signum(n.z));
    }

    /**
     * Куда игрок жмёт кнопками движения, в мировых координатах (или null).
     * Where the player pushes with the movement keys, in world coordinates (or null).
     */
    private static Vec3 moveIntentWorld(Player p, ClimbState s) {
        float strafe = p.xxa, forward = p.zza;
        if (strafe * strafe + forward * forward < 1.0E-4F) {
            return null;
        }
        Vector3f v = localInput(strafe, forward, p.getYRot());
        s.moveFrame().transform(v);
        if (v.lengthSquared() < 1.0E-8F) {
            return null;
        }
        v.normalize();
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Та же математика, что Entity.getInputVector, но результат в локальной рамке игрока.
     * The same math as Entity.getInputVector, but the result is in the player's local frame.
     */
    static Vector3f localInput(double x, double z, float yawDeg) {
        float sin = Mth.sin(yawDeg * DEG);
        float cos = Mth.cos(yawDeg * DEG);
        return new Vector3f((float) (x * cos - z * sin), 0.0F, (float) (z * cos + x * sin));
    }

    // ------------------------------------------------------------------------------------------
    // поворот рамки
    // orientation

    /**
     * Повернуть рамку к нормали target: доля оставшегося угла, но не меньше и не больше
     * пределов из Settings. Ось поворота - кратчайшая (параллельный перенос). При перевороте почти на 180
     * градусов (упал с потолка) - крен вокруг направления взгляда, чтобы игрок смотрел туда же.
     * Turn the frame to the normal target: a share of the remaining angle, but within the limits from Settings. The axis of
     * the turn is the shortest one (parallel transport). On a flip of almost 180 degrees (fell off a ceiling) - a roll
     * around the look direction, so that the player keeps looking the same way.
     */
    static void rotateFrameToward(Quaternionf frame, Vec3 target, float yawDeg, float speed, float minDeg, float maxDeg) {
        Vector3f u = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        Vector3f t = new Vector3f((float) target.x, (float) target.y, (float) target.z).normalize();
        float angle = (float) Math.acos(Mth.clamp(u.dot(t), -1.0F, 1.0F));
        if (angle < 1.0E-4F) {
            return;
        }
        float min = minDeg * DEG;
        float max = maxDeg * DEG;
        float step = Math.min(angle, Math.min(max, Math.max(angle * speed, min)));

        Vector3f axis;
        if (angle > 175.0F * DEG) {
            // (почти) вверх ногами, например падение с потолка: крен вокруг направления взгляда, чтобы игрок смотрел в ту же
            // точку, а не делал сальто
            // (almost) upside down, e.g. dropping from a ceiling: roll around the facing direction,
            // so the player keeps looking at the same spot instead of doing a somersault
            axis = frame.transform(localInput(0.0, 1.0, yawDeg));
            axis.sub(new Vector3f(t).mul(axis.dot(t)));
            if (axis.lengthSquared() < 1.0E-8F) {
                axis = frame.transform(new Vector3f(1.0F, 0.0F, 0.0F));
            }
        } else {
            axis = u.cross(t, new Vector3f());
        }
        axis.normalize();
        frame.premul(new Quaternionf().rotationAxis(step, axis)).normalize();
    }

    /**
     * 31.12: плавная камера: рамка модели поворачивается к to с обычной скоростью, как раньше поворачивалось всё, а рамка камеры
     * догоняет её на пружине.
     * The smooth camera: the model's frame turns to to at the ordinary speed, as everything used to turn, and the camera frame catches
     * up with it on a spring.
     */
    private static void turnSmoothly(ClimbState s, Vec3 to, float yawDeg) {
        Quaternionf body = s.moveFrame();
        Vector3f up = body.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        boolean flipping = up.x * to.x + up.y * to.y + up.z * to.z < -0.77 * to.length(); // дальше 140 градусов / farther than 140 degrees
        rotateFrameToward(body, to, yawDeg, (float) CalmView.RULE_SPEED, (float) CalmView.RULE_MIN, (float) CalmView.RULE_MAX);
        if (s.spring.step(s.frame, body, flipping, Settings.cameraSmooth() * 20.0F, Settings.cameraLag())) {
            s.bodyTilt.identity();
        } else {
            s.bodyTilt.set(body).mul(s.frame.conjugate(new Quaternionf())).normalize();
        }
    }

    /**
     * 31.12: точка тела, посчитанная по рамке камеры, -> где она на нарисованной модели (поворот вокруг кубика у ног).
     * A point of the body computed by the camera frame -> where it is on the drawn model (a turn around the foot cube).
     */
    public static Vec3 onModel(Player p, float partialTick, Vec3 point) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.bodyTilt) && ClimbState.isIdentity(s.prevBodyTilt)) {
            return point;
        }
        Vec3 a = anchorLerp(p, partialTick);
        return a.add(rotate(s.prevBodyTilt.slerp(s.bodyTilt, Math.min(partialTick, 1.0F), new Quaternionf()), point.subtract(a)));
    }

    /**
     * 31.12: рамка для отрисовки модели: при плавной камере модель впереди неё. Null - всё как в ванилле.
     * The frame for drawing the model: with the smooth camera the model is ahead of it. Null - everything is as in vanilla.
     */
    public static Quaternionf modelFrame(Player p, float partialTick) {
        ClimbState s = state(p);
        Quaternionf frame = renderFrame(p, partialTick);
        if (ClimbState.isIdentity(s.bodyTilt) && ClimbState.isIdentity(s.prevBodyTilt)) {
            return frame;
        }
        if (frame == null) {
            frame = renderFrameAny(p, s, partialTick);
        }
        return frame.premul(s.prevBodyTilt.slerp(s.bodyTilt, Math.min(partialTick, 1.0F), new Quaternionf())).normalize();
    }

    /**
     * Когда рамка вернулась вертикально, у неё может остаться поворот вокруг вертикали.
     * Переносим его в yaw игрока, рамка становится ровно единичной - ванильный код видит обычные углы.
     * When the frame has returned upright, it may still have a turn around the vertical. We move it to the player's yaw, the
     * frame becomes exactly identity - vanilla code sees ordinary angles.
     */
    static void absorbTwist(Player p, ClimbState s) {
        if (ClimbState.isIdentity(s.frame) || s.upY() < 0.99999F) {
            return;
        }
        float psi = 2.0F * (float) Math.atan2(s.frame.y, s.frame.w);
        float deg = psi * Mth.RAD_TO_DEG;
        if (Math.abs(deg) > 1.0E-4F) {
            p.setYRot(p.getYRot() - deg);
            p.yRotO -= deg;
            p.yHeadRot -= deg;
            p.yHeadRotO -= deg;
            p.yBodyRot -= deg;
            p.yBodyRotO -= deg;
            if (p.level().isClientSide) {
                com.catstope.gravityclimb.client.HandSway.turned(p, deg); // 26.12: рука не дрожит / the hand does not tremble
            }
            s.prevFrame.rotateY(-psi);
        }
        s.frame.identity();
        if (ClimbState.isIdentity(s.prevFrame)) {
            s.prevFrame.identity();
        }
    }

    /**
     * То же для повёрнутой рамки goal: когда «верх» уже совпал, остаток поворота вокруг него уходит в yaw.
     * The same for a turned frame goal: when "up" already matches, the rest of the turn around it goes into yaw.
     */
    public static void absorbTwistTo(Player p, ClimbState s, Quaternionf goal) {
        Quaternionf left = goal.conjugate(new Quaternionf()).mul(s.frame);
        if (left.transform(new Vector3f(0.0F, 1.0F, 0.0F)).y < 0.99999F) {
            return;
        }
        float psi = 2.0F * (float) Math.atan2(left.y, left.w);
        float deg = psi * Mth.RAD_TO_DEG;
        if (Math.abs(deg) > 1.0E-4F) {
            p.setYRot(p.getYRot() - deg);
            p.yRotO -= deg;
            p.yHeadRot -= deg;
            p.yHeadRotO -= deg;
            p.yBodyRot -= deg;
            p.yBodyRotO -= deg;
            if (p.level().isClientSide) {
                com.catstope.gravityclimb.client.HandSway.turned(p, deg); // 26.12: рука не дрожит / the hand does not tremble
            }
            s.prevFrame.rotateY(-psi);
        }
        s.frame.set(goal);
    }

    // ------------------------------------------------------------------------------------------
    // глаза и высота камеры
    // eye / camera height

    /**
     * Расстояние глаз от центра кубика у ног вдоль «верха» рамки. Берётся из актуальных размеров
     * (Pehkui меняет высоту глаз там). Может быть отрицательным - глаза ниже центра (крошечные модели).
     * Distance of the eyes from the foot cube centre along the frame's "up". Taken from the current dimensions (Pehkui
     * changes the eye height there). May be negative - the eyes are below the centre (tiny models).
     */
    static float fullEyeOffset(Player p) {
        // каждый раз спрашиваем текущие размеры (моды размера вроде Pehkui меняют высоту глаз именно там, а поле eyeHeight
        // обновляется только при пересчёте размеров)
        // ask for the current dimensions every time (scaling mods such as Pehkui change the eye height there,
        // the cached eyeHeight field is only updated when the dimensions get refreshed)
        float eye = p.getDimensions(p.getPose()).eyeHeight();
        float half = p.getBbWidth() * 0.5F;
        // бывает отрицательным: глаза ниже середины кубика у ног (крошечные или плоские модели)
        // may be negative: eyes lower than the middle of the foot cube (tiny or flat models)
        return Math.max(-half + 0.01F * half, eye - half);
    }

    /**
     * Плавно обновить высоту глаз; если над головой (по «верху» рамки) блок - опустить камеру,
     * чтобы она не заходила в блоки. Отступ пропорционален размеру модели.
     * Smoothly update the eye height; if there is a block above the head (along the frame's "up") - lower the camera so that
     * it does not get into blocks. The distance is proportional to the model size.
     */
    private static void updateEye(Player p, ClimbState s) {
        float full = fullEyeOffset(p);
        float target = full;
        if (s.active()) {
            Vec3 up = s.up();
            // пока тело переворачивается - от картинки
            // while the body is turning over - from the picture
            Vec3 c = anchor(p).add(WallJump.turnOffset(s, up, 1.0F));
            float clearanceDist = Settings.cameraClearance() * Math.min(1.0F, p.getBbWidth() / Config.CLIMB_BOX_SIZE);
            float reach = full + clearanceDist;
            if (p.isPassenger()) {
                // 26.12: в лодке и вагонетке ноги сидящего ниже днища, в самой земле. Луч от них сразу упирался в блок, мод решал,
                // что над головой потолок, и опускал камеру под землю (автор). Меряем от середины тела: потолок по-прежнему виден.
                // in a boat or minecart the feet of a sitting player are below the bottom, inside the ground. A ray from them hit a
                // block at once, the mod thought there was a ceiling overhead and lowered the camera under the ground (the author).
                // We measure from the middle of the body: a real ceiling is still noticed.
                float middle = full * 0.6F;
                Vec3 from = c.add(up.scale(middle));
                if (full > 0.0F && p.level().getBlockState(BlockPos.containing(from)).getCollisionShape(p.level(), BlockPos.containing(from)).isEmpty()) {
                    target = Mth.clamp(middle + clearance(p, from, up, reach - middle) - clearanceDist, middle, full);
                }
            } else if (full > 0.0F && reach > 1.0E-3F) {
                // глаза выше центра кубика у ног: не пускаем их в потолок
                // eyes above the foot cube centre: keep them out of ceilings
                // смотрим и вперёд вдоль поверхности (но не вдоль нормали: на полу тяжесть направлена вниз, вторая точка у
                // крошечных игроков попадала в землю, и камера прилипала к ней)
                // also look ahead along the surface (never along the normal: on the floor gravity points down,
                // which put the second start point inside the ground for tiny players and glued the camera to it)
                Vec3 dm = p.getDeltaMovement();
                Vec3 ahead = c.add(dm.subtract(up.scale(dm.dot(up))));
                float free = clearance(p, c, up, reach);
                if (p.level().getBlockState(BlockPos.containing(ahead)).getCollisionShape(p.level(), BlockPos.containing(ahead)).isEmpty()) {
                    free = Math.min(free, clearance(p, ahead, up, reach));
                }
                float lowest = Math.min(full, -p.getBbWidth() * 0.49F);
                target = Mth.clamp(free - clearanceDist, lowest, full);
            }
        }
        float k = target < s.eyeOffset ? 0.6F : 0.3F;
        s.eyeOffset += (target - s.eyeOffset) * k;
    }

    /**
     * Свободное расстояние от точки from в направлении dir до первого блока (луч).
     * Free distance from the point from in the direction dir to the first block (a ray).
     */
    private static float clearance(Player p, Vec3 from, Vec3 dir, float reach) {
        Vec3 to = from.add(dir.scale(reach));
        HitResult hit = p.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (hit.getType() == HitResult.Type.MISS) {
            return reach;
        }
        return (float) hit.getLocation().distanceTo(from);
    }

    // ------------------------------------------------------------------------------------------
    // движение
    // movement

    /**
     * 31.12: в воздухе летит ваниль, и она управляет по yaw. Пока рамка не выпрямилась (только что сошёл со стены), переводим клавиши
     * так, чтобы «вперёд» осталось тем же, что на стене.
     * In the air vanilla flies the player and steers by yaw. Until the frame has straightened up (just left a wall), the keys are
     * converted so that "forward" stays the same as on the wall.
     */
    public static Vec3 airInput(Player p, Vec3 input) {
        ClimbState s = state(p);
        if (!p.isControlledByLocalInstance() || !p.level().isClientSide || s.attached || s.hasCustomGravity() || WallJump.flying(s)
                || DeckJump.flying(s) || s.standsStraight() || !physicsActive(p, s) || input.x * input.x + input.z * input.z < 1.0E-7) {
            return input;
        }
        Vector3f w = s.moveFrame().transform(localInput(input.x, input.z, p.getYRot()));
        double flat = Math.sqrt(w.x * w.x + w.z * w.z), len = Math.sqrt(input.x * input.x + input.z * input.z);
        if (flat < 0.3 * len) {
            return input; // «вперёд» смотрит почти вверх или вниз / "forward" points almost up or down
        }
        // обратно из мира в клавиши: поворот, обратный localInput / back from the world to the keys: the reverse of localInput
        float yaw = p.getYRot() * DEG;
        double sin = Mth.sin(yaw), cos = Mth.cos(yaw), x = w.x * len / flat, z = w.z * len / flat;
        return new Vec3(x * cos + z * sin, input.y, z * cos - x * sin);
    }

    /**
     * Движение по стене/потолку вместо ванильного travel. Возвращает true, если ваниль надо пропустить.
     * На ровном полу с вертикальной рамкой работает ваниль. Особенности: сцепление на рёбрах как у
     * обычного блока (лёд не раскачивает); прилипание на рёбрах не сильнее ходьбы (гиганты не застревают);
     * скорость «от поверхности» поворачивается вдоль новой грани (маленькие/быстрые не отлетают);
     * множитель скорости блока (мёд, песок душ) вдоль поверхности; Shift - защита от падения с края;
     * шаг по невысоким уступам вдоль нормали.
     *
     * Movement on a wall or ceiling instead of vanilla travel. Returns true if vanilla must be skipped. On a level floor
     * with an upright frame vanilla works. Features: grip on edges as on an ordinary block (ice does not swing the player);
     * sticking at edges is not stronger than walking (giants do not get stuck); the speed "away from the surface" is turned
     * along the new face (small and fast ones do not fly off); the block speed factor (honey, soul sand) along the surface;
     * Shift - protection from falling over an edge; a step over low ledges along the normal.
     */
    public static boolean tryTravel(Player p, Vec3 input) {
        // только свой игрок на клиенте. На сервере игра тоже вызывает travel у игрока каждый тик (позицию потом
        // всё равно ставит по пакету клиента), и наша физика там лишь портила бы состояние: например, сброс высоты
        // падения у прилипшего игрока съедал урон от падения при своей гравитации.
        // 22.12: но и ронять прилипшего игрока по низу мира ванили не даём (UnderFeet.serverTravel).
        // only the local player on the client. On the server the game also calls travel for the player every tick (it then
        // sets the position by the client's packet anyway), and our physics there would only spoil the state: for example,
        // resetting the fall height of an attached player ate up fall damage with own gravity. But vanilla is not allowed to
        // drop an attached player down the world either (UnderFeet.serverTravel).
        if (!p.level().isClientSide) {
            return UnderFeet.serverTravel(p, state(p));
        }
        if (!p.isControlledByLocalInstance()) {
            return false;
        }
        ClimbState s = state(p);
        if (!physicsActive(p, s)) {
            return false;
        }
        if (!s.attached) {
            if (DeckJump.travel(p, s, input)) {
                return true; // 26.12: прыжок с палубы корабля / a jump off a ship's deck
            }
            // своя гравитация: в воздухе падаем в её сторону сами (ваниль тянула бы вниз мира)
            // после прыжка со стены - тоже: управление и касания считаем для лежащего в воздухе тела (WallJump)
            // own gravity: in the air we fall in its direction ourselves (vanilla would pull down the world); after a wall
            // jump too: control and touches are computed for a body lying in the air (WallJump)
            return (s.hasCustomGravity() || WallJump.flying(s)) && GravityLogic.airTravel(p, s, input);
        }
        // лазание по штуке Create: шаг и столкновения с её блоками - в её координатах (план PLAN_LOCAL_COORDS, шаг 1)
        // climbing on a Create contraption: the step and the collisions with its blocks are in its coordinates (plan
        // PLAN_LOCAL_COORDS, step 1)
        // 26.12: и по кораблю Sable, с любой стороны / and on a Sable ship, on any side
        if (s.enabled && s.carrier != null && s.carrier.alignsHitbox() && s.carrier.isValid()
                && s.alignedAxis != null && s.carrier.equals(s.alignedFor)) {
            return travelOnCarrier(p, s, input);
        }
        Vec3 n = s.surfaceNormal;
        // обычный пол и ровная рамка: пусть ваниль делает всё как всегда
        // plain floor and upright frame: let vanilla do exactly what it always does
        if (!s.hasCustomGravity() && n.y > 0.999 && s.standsStraight()) {
            return false;
        }

        Level level = p.level();
        Vec3 centre = anchor(p);
        // 22.12: блок под ногами - из одного места (UnderFeet), под всей подошвой; на рёбрах - точка под серединой ног
        // the block underfoot comes from one place (UnderFeet), under the whole sole; on edges - the point under the middle
        // of the feet
        BlockPos support = s.carrier == null && isFace(n) ? UnderFeet.find(p, Direction.getNearest(n.x, n.y, n.z)) : null;
        if (support == null) {
            support = BlockPos.containing(centre.subtract(n.scale(p.getBbWidth() * 0.5 + 0.25)));
        }
        BlockState supportState = level.getBlockState(support);
        float friction = supportState.getFriction(level, support, p);
        if (!isFace(n)) {
            // огибаем ребро: берём обычное сцепление, иначе лёд и слизь раскачивают игрока вокруг ребра
            // rounding an edge: use normal grip, otherwise ice / slime swing back and forth around the edge
            friction = Math.min(friction, 0.6F);
        }
        float speed = p.getSpeed() * (0.21600002F / (friction * friction * friction));
        if (level.getBlockState(BlockPos.containing(centre)).is(Blocks.VINE)) {
            speed *= Settings.vineSpeed(); // 22.12: в лианах пробираться чуть тяжелее / getting through vines is slightly harder
        }

        Vec3 move = Vec3.ZERO;
        double lenSq = input.lengthSqr();
        if (lenSq >= 1.0E-7) {
            Vec3 in = (lenSq > 1.0 ? input.normalize() : input).scale(speed);
            Vector3f w = localInput(in.x, in.z, p.getYRot());
            s.moveFrame().transform(w); // 31.12: по модели, а не по отстающей камере / by the model, not by the lagging camera
            move = new Vec3(w.x, w.y, w.z);
            // оставить вдоль поверхности, той же длины
            // keep it on the surface, same length
            double len = move.length();
            Vec3 tangent = move.subtract(n.scale(move.dot(n)));
            if (tangent.lengthSqr() > 1.0E-10) {
                move = tangent.normalize().scale(len);
            }
        }

        double stick = Settings.stickForce() * (p.getBbWidth() / Config.CLIMB_BOX_SIZE);
        // 20.12: ход ленты (rideSurface, прошлый тик) на ребре тоже считается шагом - иначе на медленной ленте
        // прижатие перебивало её ход и игрок застревал на краю
        // the belt's run (rideSurface, last tick) counts as a step on an edge too - otherwise on a slow belt pressing
        // overpowered its run and the player got stuck at the edge
        double walk = Math.max(move.length(), s.rideMove.length());
        if (!isFace(n) && walk > 1.0E-5) {
            // огибаем ребро: блок гасит прижатие только по одной оси, остальное тянет против ходьбы. Не даём ему быть
            // сильнее самой ходьбы (большие хитбоксы и медленная ходьба застревали на рёбрах).
            // rounding an edge: the block only cancels the stick along one axis, the rest pulls against walking.
            // Never let it be stronger than the walk itself (big hitboxes / slow walking got stuck on edges).
            stick = Math.min(stick, walk * 0.6);
        }
        if (!isFace(n) && !s.onTrueSurface && s.rideMove.lengthSqr() > 1.0E-10 && move.lengthSqr() < 1.0E-10) {
            // 20.12 (4): через ребро везёт лента (сам игрок не идёт) - тяги к углу нет совсем. Остаток тяги после
            // столкновения тянул назад на ленту сильнее её хода на малой скорости (16 об/мин: ~0.018 против ~0.015).
            // Лента ведёт по дуге вокруг ребра сама; отходим от поверхности за перекат лишь на сотые доли блока.
            // 20.12 (7): только на настоящем ребре - на наклонной ленте (нормаль тоже не по осям) тяга нужна,
            // иначе игрок медленно отходил от полотна (лог: зазор 0.26 -> 0.38) и отцеплялся.
            // a belt carries over the edge (the player himself does not walk) - no pull to the corner at all. The rest of
            // the pull after a collision dragged back onto the belt more strongly than its run at low speed (16 rpm: ~0.018
            // against ~0.015). The belt leads along an arc around the edge itself; during the roll we move away from the
            // surface only by hundredths of a block. Only on a real edge - on a sloped belt (its normal is not along the
            // axes either) the pull is needed, otherwise the player slowly moved away from the band (log: gap 0.26 -> 0.38)
            // and detached.
            stick = 0.0;
        }
        // пока прилипли, ничто не уносит от поверхности: скорость от прошлой грани поворачиваем вдоль новой (той же
        // величины), иначе быстрые и крошечные игроки слетают с внешних рёбер и медленно возвращаются
        // while attached nothing moves us away from the surface: momentum from the previous face is turned along
        // the new one (same speed), otherwise fast or tiny players fly off outer edges and get pulled back slowly
        Vec3 carried = p.getDeltaMovement();
        if (!isFace(n) && s.rideMove.lengthSqr() > 1.0E-10) {
            // 20.12 (3): лента везёт, а игрок на ребре (в т.ч. на «ступеньках» наклонной ленты). Прижатие к ребру
            // (по диагонали) блок гасит только по одной оси, остальное копилось от тика к тику (вдоль нормали скорость
            // почти не затухает) и тянуло назад на ленту: на малой скорости ленты игрок застревал в углу.
            // Накопленное прижатие сбрасываем - остаётся только прижатие этого тика, оно слабее хода ленты.
            // a belt carries, and the player is on an edge (including the "steps" of a sloped belt). Of the (diagonal)
            // pressing to the edge the block cancels only one axis, the rest piled up from tick to tick (the speed hardly
            // fades along the normal) and pulled back onto the belt: at a low belt speed the player got stuck in the corner.
            // The piled-up pressing is dropped - only this tick's pressing remains, it is weaker than the belt's run.
            double into = carried.dot(n);
            if (into < 0.0) {
                carried = carried.subtract(n.scale(into));
            }
        }
        double away = carried.dot(n);
        if (away > 0.0) {
            double speedBefore = carried.length();
            Vec3 along = carried.subtract(n.scale(away));
            carried = along.lengthSqr() > 1.0E-12 ? along.normalize().scale(speedBefore) : Vec3.ZERO;
        }
        Vec3 velocity = carried.add(move).subtract(n.scale(stick));
        if (p.isShiftKeyDown()) {
            Vec3 axis = beltAxisUnder(p, s, n);
            velocity = axis != null ? holdBeltSides(p, velocity, n, axis) : backOffFromEdge(p, velocity, n);
        }
        p.setDeltaMovement(velocity);
        if (isFace(n) && tryLocalStep(p, velocity, n)) {
            // перешагнули низкий уступ: дальше только прижимаемся к поверхности
            // stepped over a small ledge: only press onto the surface now
            p.move(MoverType.SELF, n.scale(Math.min(velocity.dot(n), 0.0)));
        } else {
            p.move(MoverType.SELF, velocity);
        }
        if (s.hasCustomGravity() && s.carrier == null && n.dot(s.gravityUp()) > 0.999 && UnderFeet.bounce(p, s, velocity)) {
            // 22.12: ухватились за «пол» ещё на лету, на последних сантиметрах, и на этом шаге упали на слизь/кровать
            // grabbed the "floor" while still in flight, in the last centimetres, and on this step fell on slime or a bed
            s.attached = false;
            p.setOnGround(false);
            return true;
        }
        UnderFeet.step(p); // 22.12: «наступить» на блок (магма, слизь, блоки других модов) / "step on" the block (magma, slime, blocks of other mods)

        velocity = p.getDeltaMovement();
        double vn = velocity.dot(n);
        Vec3 vt = velocity.subtract(n.scale(vn));
        float tangentFriction = friction * 0.91F;
        // множитель скорости блока (мёд, песок душ) - вдоль поверхности; ваниль применила бы его только к X/Z мира
        // block speed factor (honey, soul sand) along the surface; vanilla would apply it to world X/Z only
        float speedFactor = supportState.getBlock().getSpeedFactor();
        vn = Mth.clamp(vn * 0.98, -0.6, 0.0); // пока прилипли, от поверхности не отходим / never drift away from the surface while attached
        p.setDeltaMovement(vt.scale(tangentFriction * speedFactor).add(n.scale(vn)));

        p.setOnGround(true);
        p.resetFallDistance();
        p.calculateEntityAnimation(true);
        return true;
    }

    /**
     * Пока true, наша обрезка движения о движущиеся структуры (EntityMixin) выключена: шаг по штуке уже обрезан.
     * While true, our clipping of movement against moving structures (EntityMixin) is off: the contraption step is already
     * clipped.
     */
    private static final ThreadLocal<Boolean> SKIP_MOVING_CLIP = ThreadLocal.withInitial(() -> false);

    /**
     * Шаг игрока, прилипшего к штуке Create (лазание), в координатах штуки (18.12, план PLAN_LOCAL_COORDS, шаг 1).
     * Там блоки штуки стоят ровно и неподвижно, поэтому скорость её вращения на расчёт не влияет.
     * 1) клавиши и прижатие к поверхности переводим в координаты штуки;
     * 2) столкновения с блоками штуки - ванильным способом (Shapes.collide): ровная коробка игрока (повёрнутый хитбокс,
     *    alignedLocalBox) против ровных коробок блоков, по осям по очереди - сначала ось нормали, потом две вдоль поверхности;
     * 3) готовое смещение - обратно в мир и ванильным движением через обычные блоки мира (наша старая обрезка о штуки
     *    в этот момент выключена, чтобы не резать дважды);
     * 4) скорость гасим по тем осям штуки, где упёрлись, и трение/прижатие - тоже в её координатах.
     * Не входит (шаг 2 плана): поиск поверхности и перекаты через рёбра, шаг на полублок по штуке, свойства блоков
     * штуки (лёд, мёд) - трение пока обычное.
     *
     * A step of a player attached to a Create contraption (climbing) in the contraption's coordinates (plan
     * PLAN_LOCAL_COORDS, step 1). The contraption's blocks stand straight and still there, so its spinning speed does not
     * affect the computation.
     * 1) the keys and the pressing to the surface are converted to the contraption's coordinates;
     * 2) collisions with the contraption's blocks go the vanilla way (Shapes.collide): the player's straight box (the turned
     * hitbox, alignedLocalBox) against the straight boxes of blocks, axis by axis - first the normal axis, then the two
     * along the surface;
     * 3) the resulting shift goes back to the world and through ordinary world blocks (our old clipping against contraptions
     * is off at this moment so as not to cut twice);
     * 4) the speed is cancelled along those contraption axes where we ran into something, and friction and pressing are in
     * its coordinates too.
     * Not included (step 2 of the plan): surface search and rolls over edges, stepping up half a block on a contraption,
     * properties of contraption blocks (ice, honey) - friction is ordinary for now.
     */
    private static boolean travelOnCarrier(Player p, ClimbState s, Vec3 input) {
        MovingSurface c = s.carrier;
        Direction axis = s.alignedAxis;
        // 19.12: сначала выйти из блоков штуки по своей стороне (если залез), потом уже шаг и прижатие
        // first get out of the contraption's blocks along our side (if we got in), and only then the step and the pressing
        pushOutLocal(p, s, c);
        // 19.12 (3): и из блоков мира - по кратчайшему направлению наружу (застревание в узких местах)
        // and out of world blocks - along the shortest direction outwards (getting stuck in narrow places)
        pushOutOfWorld(p, s, c, axis);
        Vec3 nL = c.dirToLocal(s.surfaceNormal);
        double nLen = nL.length();
        if (nLen < 1.0E-6 || !Double.isFinite(nLen)) {
            return false;
        }
        nL = nL.scale(1.0 / nLen);
        if (s.carrierNormalLocal != null && c.equals(s.carrierNormalFor)) {
            // 19.12 (2): прижимаем к запомненной стороне в координатах штуки (не к нормали в мире - на быстрой
            // штуке она к этому моменту могла устареть, и прижатие толкало игрока вбок/внутрь паруса)
            // press to the remembered side in the contraption's coordinates (not to the normal in the world - on a fast
            // contraption it could be outdated by this moment, and pressing pushed the player sideways or into the sail)
            nL = s.carrierNormalLocal;
        }
        boolean face = isFace(nL);

        float friction = 0.6F; // обычные блоки; свойства блоков штуки - позже / ordinary blocks; properties of contraption blocks - later
        float speed = p.getSpeed() * (0.21600002F / (friction * friction * friction));

        // 1) клавиши: направление по рамке игрока (в мире), сразу в координаты штуки, вдоль поверхности
        // 1) keys: the direction by the player's frame (in the world), at once to the contraption's coordinates, along the
        // surface
        Vec3 moveL = Vec3.ZERO;
        double lenSq = input.lengthSqr();
        // 21.12 (6): на наклонной ленте Shift - как на обычной: лента не везёт, сам медленно идёшь. На штуках Create - стоим
        // on a sloped belt Shift works as on an ordinary one: the belt does not carry, you walk slowly yourself. On Create
        // contraptions - we stand
        // 26.12: и на корабле так же, на лентах и на палубе (решение автора)
        // and the same on a ship, on belts and on the deck (the author's decision)
        boolean sneakWalk = p.isShiftKeyDown() && c.sneakWalks(p, c.toLocal(anchor(p)), nL);
        if (lenSq >= 1.0E-7 && (!p.isShiftKeyDown() || sneakWalk)) {
            Vec3 in = (lenSq > 1.0 ? input.normalize() : input).scale(speed);
            Vector3f w = localInput(in.x, in.z, p.getYRot());
            s.moveFrame().transform(w); // 31.12: по модели, а не по отстающей камере / by the model, not by the lagging camera
            moveL = c.dirToLocal(new Vec3(w.x, w.y, w.z));
            double len = moveL.length();
            Vec3 tangent = moveL.subtract(nL.scale(moveL.dot(nL)));
            moveL = tangent.lengthSqr() > 1.0E-10 ? tangent.normalize().scale(len) : Vec3.ZERO;
        }
        double stick = Settings.stickForce() * (p.getBbWidth() / Config.CLIMB_BOX_SIZE);
        if (!face && moveL.lengthSqr() > 1.0E-10) {
            // на ребре прижатие не сильнее самого шага
            // on an edge the pressing is not stronger than the step itself
            stick = Math.min(stick, moveL.length() * 0.6);
        }
        // 21.12: ход самой поверхности (полотно наклонной ленты). Добавляем только к шагу этого тика, в скорость игрока
        // не записываем: иначе ход копился бы от тика к тику и игрока разгоняло бы быстрее ленты. Shift - стоим.
        // the run of the surface itself (the band of a sloped belt). Added only to this tick's step and not written into the
        // player's speed: otherwise the run would pile up from tick to tick and speed the player up beyond the belt. Shift -
        // we stand.
        Vec3 rideL = p.isShiftKeyDown() ? null : c.surfaceMotion(p, c.toLocal(anchor(p)), nL);
        boolean riding = rideL != null && rideL.lengthSqr() > 1.0E-10;
        if (!riding) {
            rideL = Vec3.ZERO;
        }
        // 21.12 (3): быстрый ход - маленькими шагами. Первый шаг идёт вместе с ходьбой и прижатием, остальные - ниже
        // a fast run - in small steps. The first step goes together with walking and pressing, the others are below
        int rideSteps = riding ? rideSteps(rideL.length()) : 1;
        double rideFull = rideL.length();
        rideL = rideL.scale(1.0 / rideSteps);
        if (riding && !face) {
            // на ребре (торец ленты) прижатие слабее хода, а если игрок сам не идёт - обычного прижатия нет: на малой
            // скорости оно перебивало ход ленты, и игрок застревал в углу (то же было на обычной ленте, 20.12)
            // остаётся только поправка на дугу: ход по касательной уводит от ребра на v*v/(2r) за тик (r - от центра
            // кубика до ребра). На малой скорости она ничтожна, на 256 об/мин без неё относило почти на блок.
            // 21.12 (2): по полной скорости вдоль поверхности (ход ленты + ходьба) - иначе идущий по ходу ленты отлипал
            // on an edge (a belt's end) the pressing is weaker than the run, and if the player himself does not walk there
            // is no ordinary pressing: at low speed it overpowered the belt's run and the player got stuck in the corner
            // (the same happened on an ordinary belt); only a correction for the arc remains: a run along the tangent leads
            // away from the edge by v*v/(2r) per tick (r - from the cube centre to the edge). At low speed it is negligible,
            // at 256 rpm without it the player was carried off by almost a block. By the full speed along the surface (the
            // belt's run + walking) - otherwise one walking along the belt's run came off
            Vec3 along = c.dirToLocal(p.getDeltaMovement());
            double v = along.subtract(nL.scale(along.dot(nL))).add(moveL).add(rideL).length();
            double arc = Math.min(v * v / (p.getBbWidth() * Math.sqrt(2.0)), v * 0.6);
            stick = moveL.lengthSqr() > 1.0E-10 ? Math.max(Math.min(stick, moveL.add(rideL).length() * 0.6), arc) : arc;
        }
        Vec3 carriedL = c.dirToLocal(p.getDeltaMovement());
        if (riding && !face) {
            double into = carriedL.dot(nL);
            if (into < 0.0) {
                // накопленное прижатие на ребре тоже не тянет назад
                // the piled-up pressing does not pull back on an edge either
                carriedL = carriedL.subtract(nL.scale(into));
            }
        }
        double away = carriedL.dot(nL);
        if (away > 0.0) {
            // пока прилип, ничто не уносит от поверхности: скорость от прошлой грани поворачиваем вдоль новой
            // while attached nothing carries away from the surface: the speed from the previous face is turned along the new
            // one
            double speedBefore = carriedL.length();
            Vec3 along = carriedL.subtract(nL.scale(away));
            carriedL = along.lengthSqr() > 1.0E-12 ? along.normalize().scale(speedBefore) : Vec3.ZERO;
        }
        Vec3 velL = carriedL.add(moveL).subtract(nL.scale(stick));
        if (sneakWalk && moveL.lengthSqr() > 1.0E-10) {
            velL = c.replacesWorldBlocks() ? keepOverSurface(c, c.toLocal(anchor(p)), nL, velL)
                    : keepOverBlocks(p.getBbWidth(), c, c.toLocal(anchor(p)), nL, velL, c.sneakRollAxis(p, c.toLocal(anchor(p)), nL));
        } else if (p.isShiftKeyDown()) {
            // Shift на штуке: стоим на месте (автор: так и оставить)
            // Shift on a contraption: we stand still (the author: leave it so)
            velL = nL.scale(Math.min(velL.dot(nL), 0.0));
        }
        // скорость самого игрока (без хода ленты) - только она остаётся на следующий тик
        // the player's own speed (without the belt's run) - only it remains for the next tick
        Vec3 ownL = velL;
        velL = velL.add(rideL);

        // 2) столкновения с блоками штуки в её координатах, ванильным способом
        // 19.12 (4): своя обрезка с допуском вместо ванильной (Shapes.collide). Ванильная не останавливает коробку,
        // которая уже хоть на тысячную долю внутри блока, а перевод «мир -> штука» у Create неточный (таблица синусов):
        // на одной из штук коробка через тик оказывалась на тысячные внутри грани, и прижатие проваливало игрока на 0.1.
        // 2) collisions with the contraption's blocks in its coordinates, the vanilla way, but with our own clipping with a
        // tolerance instead of the vanilla one (Shapes.collide). The vanilla one does not stop a box that is already inside
        // a block by even a thousandth, and the conversion "world -> contraption" is inexact in Create (a sine table): on
        // one of the contraptions the box turned out to be thousandths inside a face a tick later, and pressing sank the
        // player by 0.1.
        AABB box = alignedLocalBox(p, c, axis);
        List<AABB> shapes = new ArrayList<>();
        c.collectLocalBoxes(box.expandTowards(velL).inflate(0.02), shapes::add);
        double[] v = {velL.x, velL.y, velL.z};
        boolean[] hit = new boolean[3];
        Direction.Axis[] order = axisOrder(nL, velL);
        AABB b = box;
        for (Direction.Axis a : order) {
            int i = a.ordinal();
            if (Math.abs(v[i]) < 1.0E-9) {
                continue;
            }
            double allowed = collideAxis(a, b, shapes, v[i]);
            if (Math.abs(allowed - v[i]) > 1.0E-7) {
                hit[i] = true;
            }
            v[i] = allowed;
            b = switch (a) {
                case X -> b.move(allowed, 0.0, 0.0);
                case Y -> b.move(0.0, allowed, 0.0);
                case Z -> b.move(0.0, 0.0, allowed);
            };
        }
        Vec3 dL = new Vec3(v[0], v[1], v[2]);

        // 3) в мир и через обычные блоки мира (без нашей обрезки о штуки - она уже сделана выше)
        // 3) to the world and through ordinary world blocks (without our clipping against contraptions - it is already done
        // above)
        Vec3 dW = c.dirToWorld(dL);
        s.debugAsked = c.dirToWorld(velL);
        // 19.12: ванильные столкновения с блоками мира проверяют мировой осевой хитбокс, а не нашу повёрнутую коробку.
        // На наклонной штуке у опоры (подшипник, блоки мира на стыке) угол мировой коробки задевал блоки мира, хотя сам
        // игрок их не касался, и ваниль обнуляла часть шага (лог: высота в мире не менялась, игрок уходил в штуку на 0.1,
        // на следующем тике его выталкивало - «вверх-вниз»). Если наша коробка после шага не задевает новых блоков мира,
        // двигаем игрока напрямую; иначе (штука везёт в стену мира) - по-старому, через ваниль.
        // 19.12 (2): без ванили совсем - она своей ровной коробкой не пускала даже вдоль потолка из блоков мира
        // (застревание в «ползущей» позе). Шаг разрешён, если наша коробка не залезает в блоки мира глубже, чем была;
        // упёрлись - пробуем шаг только вдоль поверхности, потом укороченный шаг до упора, иначе стоим.
        // vanilla collisions with world blocks check the world axis-aligned hitbox, not our turned box. On a tilted
        // contraption near its support (a bearing, world blocks at a joint) a corner of the world box touched world blocks
        // although the player himself did not, and vanilla reset a part of the step (log: the height in the world did not
        // change, the player went 0.1 into the contraption and was pushed out in the next tick - "up and down"). So vanilla
        // is not used here at all: its straight box did not let the player even along a ceiling of world blocks (getting
        // stuck in the "crawling" pose). A step is allowed if our box does not get into world blocks deeper than it was; if
        // we ran into something - try a step only along the surface, then a shortened step up to the obstacle, otherwise we
        // stand.
        Vec3 dLdone = Vec3.ZERO;
        if (dL.lengthSqr() > 1.0E-14) {
            if (!alignedBoxHitsWorld(p, c, axis, dL)) {
                dLdone = dL;
                s.debugCarry = s.debugCarry + " | step: direct";
            } else {
                Vec3 tangent = dL.subtract(nL.scale(dL.dot(nL)));
                if (tangent.lengthSqr() > 1.0E-14 && !alignedBoxHitsWorld(p, c, axis, tangent)) {
                    dLdone = tangent;
                    s.debugCarry = s.debugCarry + " | step: world blocks, along surface";
                } else {
                    dLdone = slideAlongWorld(p, c, axis, dL, shapes);
                    s.debugCarry = s.debugCarry + String.format(" | step: world blocks, slide %.3f of %.3f", dLdone.length(), dL.length());
                }
            }
        }
        dW = c.dirToWorld(dLdone);
        if (dW.lengthSqr() > 1.0E-14) {
            p.setPos(p.position().add(dW));
        }
        if (dLdone.lengthSqr() + 1.0E-10 < dL.lengthSqr()) {
            for (int i = 0; i < 3; i++) {
                if (Math.abs(i == 0 ? dLdone.x - dL.x : i == 1 ? dLdone.y - dL.y : dLdone.z - dL.z) > 1.0E-7) {
                    // упёрлись в блоки мира по этой оси штуки - скорость по ней погасим ниже
                    // ran into world blocks along this contraption axis - the speed along it is cancelled below
                    hit[i] = true;
                }
            }
        }
        s.debugMoved = dW;
        if (riding) {
            // сколько из шага - ход ленты: по осям, где упёрлись, не больше того, что получилось пройти
            // how much of the step is the belt's run: along the axes where we ran into something, no more than what we
            // managed to pass
            Vec3 ridden = c.dirToWorld(new Vec3(hit[0] ? shorter(rideL.x, dLdone.x) : rideL.x,
                    hit[1] ? shorter(rideL.y, dLdone.y) : rideL.y, hit[2] ? shorter(rideL.z, dLdone.z) : rideL.z));
            Vec3 want = rideL.scale(rideSteps);
            Vec3 rideN = nL;
            for (int i = 1; i < rideSteps; i++) {
                Vec3 at = c.toLocal(anchor(p));
                Vec3 nn = c.replacesWorldBlocks() ? nearestLocalNormal(c, at, p.getBbWidth())
                        : nearestLocalNormal(c, at, p.getBbWidth(), rideN);
                if (nn == null || c.hiddenFace(nn)) {
                    break; // дальше - соседняя поверхность, на неё переведёт probe / beyond is a neighbouring surface, probe will pass us onto it
                }
                rideN = nn;
                Vec3 r = c.surfaceMotion(p, at, nn);
                if (r == null) {
                    break;
                }
                want = r;
                r = r.scale(1.0 / rideSteps);
                if (!isFace(nn)) {
                    // по дуге вокруг ребра
                    // along an arc around the edge
                    r = r.subtract(nn.scale(r.lengthSqr() / (p.getBbWidth() * Math.sqrt(2.0))));
                }
                AABB now = alignedLocalBox(p, c, axis);
                List<AABB> around = new ArrayList<>();
                c.collectLocalBoxes(now.expandTowards(r).inflate(0.02), around::add);
                r = clipLocal(now, around, nn, r);
                if (r.lengthSqr() > 1.0E-14 && alignedBoxHitsWorld(p, c, axis, r)) {
                    r = slideAlongWorld(p, c, axis, r, around);
                }
                if (r.lengthSqr() < 1.0E-8) {
                    break; // упёрлись / ran into something
                }
                Vec3 rw = c.dirToWorld(r);
                p.setPos(p.position().add(rw));
                ridden = ridden.add(rw);
                s.debugMoved = s.debugMoved.add(rw);
            }
            s.carrierRide = ridden;
            s.carrierRideWant = c.dirToWorld(want);
            s.carrierRideTick = p.tickCount;
            if (!c.replacesWorldBlocks()) {
                // 26.12: лента на корабле - внутренний угол (стена в конце ленты) решается так же, как у ленты в мире (probe)
                // a belt on a ship - an inner corner (a wall at the end of a belt) is decided as for a belt in the world (probe)
                s.rideMove = s.carrierRideWant;
            }
            s.debugCarry = s.debugCarry + String.format(" | surface moves us %.3f", rideFull);
        }

        // 4) скорость: гасим по осям штуки, где упёрлись; трение вдоль поверхности, прижатие не больше 0.6
        // 4) speed: cancelled along the contraption axes where we ran into something; friction along the surface, the
        // pressing at most 0.6
        double vx = hit[0] ? 0.0 : ownL.x, vy = hit[1] ? 0.0 : ownL.y, vz = hit[2] ? 0.0 : ownL.z;
        Vec3 after = new Vec3(vx, vy, vz);
        double vn = after.dot(nL);
        Vec3 vt = after.subtract(nL.scale(vn));
        vn = Mth.clamp(vn * 0.98, -0.6, 0.0);
        Vec3 finalL = vt.scale(friction * 0.91F).add(nL.scale(vn));
        p.setDeltaMovement(c.dirToWorld(finalL));

        p.setOnGround(true);
        p.resetFallDistance();
        // ноги шагают только от своей ходьбы: на время расчёта убираем из пути ход ленты
        // the legs step only from the player's own walking: for the time of the computation the belt's run is removed from
        // the path
        if (c.collidesNatively()) {
            // без хода ленты: она везёт, а не игрок идёт
            // without the belt's run: it carries, the player does not walk
            s.ownStep = riding ? s.debugMoved.subtract(s.carrierRide) : s.debugMoved;
            s.ownStepTick = p.tickCount;
        }
        animateLegs(p, s, true);
        return true;
    }

    /**
     * 21.12 (6): Shift на наклонной ленте - не дать центру кубика у ног (at) уйти за боковой край и свободный конец.
     * Край, за которым сразу другая лента (edgeContinues), не держит. Всё в координатах поверхности.
     * Shift on a sloped belt - do not let the foot cube centre (at) go beyond a side edge or a free end. An edge right
     * behind which there is another belt (edgeContinues) does not hold. Everything is in the surface's coordinates.
     */
    private static Vec3 keepOverSurface(MovingSurface c, Vec3 at, Vec3 nL, Vec3 v) {
        double[] out = {v.x, v.y, v.z};
        double[] n = {Math.abs(nL.x), Math.abs(nL.y), Math.abs(nL.z)};
        // ось, вдоль которой стоим, не трогаем
        // the axis we stand along is not touched
        int main = n[0] >= n[1] && n[0] >= n[2] ? 0 : n[1] >= n[2] ? 1 : 2;
        c.collectLocalBoxes(new AABB(at, at).inflate(1.0), bb -> {
            for (Direction.Axis a : Direction.Axis.values()) {
                int i = a.ordinal();
                if (i == main || Math.abs(out[i]) < 1.0E-9) {
                    continue;
                }
                double sign = Math.signum(out[i]);
                if (c.edgeContinues(new Vec3(i == 0 ? sign : 0.0, i == 1 ? sign : 0.0, i == 2 ? sign : 0.0))) {
                    continue;
                }
                double pos = a.choose(at.x, at.y, at.z);
                double room = Math.max(0.0, sign > 0.0 ? bb.max(a) - 0.02 - pos : pos - bb.min(a) - 0.02);
                out[i] = sign * Math.min(Math.abs(out[i]), room);
            }
        });
        return new Vec3(out[0], out[1], out[2]);
    }

    /**
     * 26.12: Shift на корабле - не дать центру кубика у ног (at) уйти туда, где под ним нет блоков. Поверхность из многих
     * блоков, поэтому проверяем опору под точкой, а не край одной плиты (keepOverSurface).
     * Shift on a ship - do not let the foot cube centre (at) go where there are no blocks under it. The surface consists of
     * many blocks, so the support under the point is checked, not the edge of one slab (keepOverSurface).
     * axis - ось вращения ленты: держим только вдоль неё (боковины), через торцы пускаем. null - держим со всех сторон.
     * axis - the belt's axis: only movement along it is held (the sides), over the ends the player may go. null - held everywhere.
     */
    static Vec3 keepOverBlocks(double width, MovingSurface c, Vec3 at, Vec3 nL, Vec3 v, Vec3 axis) {
        double half = width * 0.5;
        if (axis != null) {
            Vec3 side = axis.scale(v.dot(axis));
            return side.lengthSqr() < 1.0E-10 || blocksUnder(c, at, side, nL, half) ? v : v.subtract(side);
        }
        Vec3 tangent = v.subtract(nL.scale(v.dot(nL)));
        Vec3 normal = v.subtract(tangent);
        // целиком, потом по отдельным осям, потом стоим / the whole step, then separate axes, then stand
        for (Vec3 t : new Vec3[] {tangent, new Vec3(tangent.x, 0.0, 0.0), new Vec3(0.0, tangent.y, 0.0), new Vec3(0.0, 0.0, tangent.z)}) {
            if (t.lengthSqr() < 1.0E-10) {
                continue;
            }
            if (blocksUnder(c, at, t, nL, half)) {
                return normal.add(t);
            }
        }
        return normal;
    }

    /**
     * 26.12: останутся ли блоки постройки под центром кубика у ног (at, половина ширины half) после шага step. Смотрим на 0.02 дальше
     * шага: иначе центр выходил бы за самый край, и поверхность под ним считалась бы ребром. nL - нормаль.
     * Whether the structure's blocks remain under the foot cube centre (at, half - half of the width) after the step. We look 0.02
     * beyond the step: otherwise the centre would get past the very edge and the surface under it would count as an edge. nL - normal.
     */
    private static boolean blocksUnder(MovingSurface c, Vec3 at, Vec3 step, Vec3 nL, double half) {
        Vec3 feet = at.add(step).add(step.normalize().scale(0.02)).subtract(nL.scale(half));
        AABB under = new AABB(feet, feet.subtract(nL.scale(half))).inflate(1.0E-3);
        boolean[] ground = {false};
        c.collectLocalBoxes(under, bb -> ground[0] = true);
        return ground[0] || c.slabSupports(under);
    }

    /**
     * 26.12: то же, что nearestLocalNormal ниже, но для поверхности из многих блоков: стены рядом с лентой (поперёк или навстречу
     * прошлой нормали was) не в счёт.
     * The same as nearestLocalNormal below, but for a surface of many blocks: walls next to a belt (across or against the previous
     * normal was) do not count.
     */
    private static Vec3 nearestLocalNormal(MovingSurface c, Vec3 at, double reach, Vec3 was) {
        Vec3[] best = {null};
        double[] dist = {Double.MAX_VALUE};
        c.collectLocalBoxes(new AABB(at, at).inflate(reach * 1.5), bb -> {
            Vec3 d = at.subtract(new Vec3(Mth.clamp(at.x, bb.minX, bb.maxX), Mth.clamp(at.y, bb.minY, bb.maxY),
                    Mth.clamp(at.z, bb.minZ, bb.maxZ)));
            double len = d.length();
            if (len > 1.0E-7 && len < dist[0] && d.dot(was) > 0.1 * len) {
                dist[0] = len;
                best[0] = d.scale(1.0 / len);
            }
        });
        return best[0];
    }

    /**
     * 21.12 (3): нормаль ближайшей к точке at грани/ребра поверхности c (всё в её координатах) или null.
     * Normal of the face or edge of the surface c nearest to the point at (all in its coordinates), or null.
     */
    private static Vec3 nearestLocalNormal(MovingSurface c, Vec3 at, double reach) {
        Vec3[] best = {null};
        double[] dist = {Double.MAX_VALUE};
        c.collectLocalBoxes(new AABB(at, at).inflate(reach * 1.5), bb -> {
            Vec3 d = at.subtract(new Vec3(Mth.clamp(at.x, bb.minX, bb.maxX), Mth.clamp(at.y, bb.minY, bb.maxY),
                    Mth.clamp(at.z, bb.minZ, bb.maxZ)));
            double len = d.length();
            if (len > 1.0E-7 && len < dist[0]) {
                dist[0] = len;
                best[0] = d.scale(1.0 / len);
            }
        });
        return best[0];
    }

    /**
     * 21.12 (3): сдвиг v коробки box, обрезанный о коробки shapes по осям (как в шаге по штуке: сначала ось нормали).
     * The shift v of the box box clipped against the boxes shapes axis by axis (as in the contraption step: first the normal
     * axis).
     */
    static Vec3 clipLocal(AABB box, List<AABB> shapes, Vec3 nL, Vec3 v) {
        double[] d = {v.x, v.y, v.z};
        for (Direction.Axis a : axisOrder(nL, v)) {
            int i = a.ordinal();
            d[i] = collideAxis(a, box, shapes, d[i]);
            box = box.move(i == 0 ? d[0] : 0.0, i == 1 ? d[1] : 0.0, i == 2 ? d[2] : 0.0);
        }
        return new Vec3(d[0], d[1], d[2]);
    }

    /**
     * 21.12 (3): шаг dL упёрся в блоки мира (или соседнюю штуку) - пройти до упора, а остаток - по отдельным осям штуки:
     * что упирается, отбрасываем, остальное проходит. Раньше отменялся весь шаг: лента прижимала игрока к блоку, и он
     * не мог уйти даже вбок.
     * The step dL ran into world blocks (or a neighbouring contraption) - go up to the obstacle, and the rest along separate
     * contraption axes: what runs into something is dropped, the other parts pass. Before, the whole step was cancelled: the
     * belt pressed the player to a block and he could not leave even sideways.
     */
    static Vec3 slideAlongWorld(Player p, MovingSurface c, Direction axis, Vec3 dL, List<AABB> shapes) {
        Vec3 done = dL.scale(freePart(p, c, axis, Vec3.ZERO, dL));
        Vec3 rest = dL.subtract(done);
        AABB box = alignedLocalBox(p, c, axis);
        for (Direction.Axis a : Direction.Axis.values()) {
            double part = a.choose(rest.x, rest.y, rest.z);
            if (Math.abs(part) < 1.0E-6) {
                continue;
            }
            part = collideAxis(a, box.move(done), shapes, part);
            Vec3 step = new Vec3(a == Direction.Axis.X ? part : 0.0, a == Direction.Axis.Y ? part : 0.0, a == Direction.Axis.Z ? part : 0.0);
            done = done.add(step.scale(freePart(p, c, axis, done, step)));
        }
        return done;
    }

    /**
     * Какую долю шага step (после сдвига done) повёрнутая коробка проходит, не залезая в блоки мира.
     * What share of the step step (after the shift done) the turned box passes without getting into world blocks.
     */
    private static double freePart(Player p, MovingSurface c, Direction axis, Vec3 done, Vec3 step) {
        if (!alignedBoxHitsWorld(p, c, axis, done.add(step))) {
            return 1.0;
        }
        double lo = 0.0, hi = 1.0;
        for (int it = 0; it < 6; it++) {
            double mid = (lo + hi) * 0.5;
            if (alignedBoxHitsWorld(p, c, axis, done.add(step.scale(mid)))) {
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return lo;
    }

    /**
     * Часть want, которую удалось пройти: в ту же сторону и не больше done; в другую сторону - 0.
     * The part of want that was passed: in the same direction and no more than done; in the other direction - 0.
     */
    private static double shorter(double want, double done) {
        return want * done <= 0.0 ? 0.0 : Math.abs(want) < Math.abs(done) ? want : done;
    }

    /**
     * 19.12: задевает ли повёрнутая коробка игрока (ровная относительно штуки c, ось axis), сдвинутая на dL
     * (в координатах штуки), блоки МИРА, которых она не касалась до сдвига. Коробка в мире - повёрнутая (OBB),
     * проверка пересечения с ровными коробками блоков - по разделяющим осям (15 осей).
     * Whether the player's turned box (straight relative to the contraption c, axis axis) shifted by dL (in the
     * contraption's coordinates) touches WORLD blocks it did not touch before the shift. In the world the box is turned
     * (OBB), the intersection with straight block boxes is checked by separating axes (15 axes).
     */
    /**
     * 19.12 (4): сдвиг коробки box по оси a на v с обрезкой о коробки boxes (всё в координатах штуки), как ванильная
     * проверка, но с допуском 0.01: блок, в который коробка залезла меньше чем на 0.01, тоже препятствие (дальше в него
     * нельзя, сдвиг 0). Блоки, в которые коробка залезла глубже, не мешают (из них выводит pushOutLocal).
     * The shift of the box box along the axis a by v clipped against the boxes boxes (all in the contraption's coordinates),
     * like the vanilla check but with a tolerance of 0.01: a block the box got into by less than 0.01 is an obstacle too (no
     * farther into it, the shift is 0). Blocks the box got into deeper do not get in the way (pushOutLocal leads out of
     * them).
     */
    private static double collideAxis(Direction.Axis a, AABB box, List<AABB> boxes, double v) {
        if (Math.abs(v) < 1.0E-9) {
            return v;
        }
        final double tol = 0.01;
        for (AABB bb : boxes) {
            boolean overlaps = true;
            for (Direction.Axis o : Direction.Axis.values()) {
                // по двум другим осям погружение меньше допуска - не перекрытие (19.12: ноги на тысячные в полу - соседний
                // блок пола считался стеной, и игрок не мог шагнуть с места)
                // along the two other axes the overlap is less than the tolerance - it is not an overlap (the feet are
                // thousandths inside the floor - the neighbouring floor block was taken for a wall, and the player could not
                // step off the spot)
                if (o != a && (box.max(o) <= bb.min(o) + tol || box.min(o) >= bb.max(o) - tol)) {
                    overlaps = false;
                    break;
                }
            }
            if (!overlaps) {
                continue;
            }
            if (v < 0.0) {
                double limit = bb.max(a) - box.min(a); // <= 0: блок «под» коробкой по этой оси / <= 0: the block is "below" the box along this axis
                if (limit <= tol) {
                    v = Math.max(v, Math.min(0.0, limit));
                }
            } else {
                double limit = bb.min(a) - box.max(a); // >= 0: блок «над» коробкой / >= 0: the block is "above" the box
                if (limit >= -tol) {
                    v = Math.min(v, Math.max(0.0, limit));
                }
            }
        }
        return v;
    }

    /**
     * Анимация ног только от собственного шага игрока: то, на сколько его провезли, из пути убираем.
     * Leg animation only from the player's own step: what he was carried by is removed from the path.
     */
    static void animateLegs(Player p, ClimbState s, boolean withHeight) {
        Vec3 ride = rideThisTick(p, s);
        double xo = p.xo, yo = p.yo, zo = p.zo;
        p.xo += ride.x;
        p.yo += ride.y;
        p.zo += ride.z;
        p.calculateEntityAnimation(withHeight);
        p.xo = xo;
        p.yo = yo;
        p.zo = zo;
    }

    /**
     * 19.12 (4): помещается ли игрок в позе с размерами width x height, если считать повёрнутой коробкой на штуке
     * (блоки своей штуки, соседних штук и мира). Для выбора позы стоя/присев/ползком: в узком месте у штуки ванильная
     * вертикальная коробка помещалась, поза оставалась «стоя», а повёрнутая коробка упиралась в стену - игрок застревал.
     * Whether the player fits in a pose of the size width x height if counted by the turned box on a contraption (blocks of
     * his contraption, of neighbouring ones and of the world). For choosing the pose stand/crouch/crawl: in a narrow place
     * near a contraption the vanilla vertical box fitted, the pose stayed "standing", and the turned box ran into a wall -
     * the player got stuck.
     */
    public static boolean alignedFitsPose(Player p, float width, float height) {
        MovingSurface c = alignedSurface(p);
        ClimbState s = state(p);
        if (c == null || s.alignedAxis == null) {
            return true;
        }
        Vec3 feet = c.toLocal(anchor(p)).subtract(axisVec(s.alignedAxis).scale(width * 0.5));
        AABB local = orientedBox(feet, s.alignedAxis, width, height);
        AABB test = local.deflate(0.01);
        boolean[] hit = {false};
        c.collectLocalBoxes(test, bb -> {
            if (bb.intersects(test)) {
                hit[0] = true;
            }
        });
        return !hit[0] && maxPenetrationLocal(p, c, local) < 0.01;
    }

    static boolean alignedBoxHitsWorld(Player p, MovingSurface c, Direction axis, Vec3 dL) {
        AABB box = alignedLocalBox(p, c, axis);
        double before = maxPenetrationLocal(p, c, box);
        double after = maxPenetrationLocal(p, c, box.move(dL));
        // 19.12 (2): по глубине, а не «задели новый блок»: вдоль потолка из блоков, в который коробка уже чуть
        // залезла, каждый следующий блок - «новый», и шаг запрещался (игрок застревал). Уменьшать глубину можно всегда.
        // by depth, not by "touched a new block": along a ceiling of blocks the box had already slightly got into, every
        // next block is "new" and the step was forbidden (the player got stuck). Reducing the depth is always allowed.
        return after > before + 1.0E-3;
    }

    /**
     * Оси штуки c в мире (единичные), или null, если поза не считается.
     * The axes of the contraption c in the world (unit ones), or null if the pose cannot be computed.
     */
    private static Vec3[] alignedAxesWorld(MovingSurface c) {
        Vec3 ax = c.dirToWorld(new Vec3(1.0, 0.0, 0.0));
        Vec3 ay = c.dirToWorld(new Vec3(0.0, 1.0, 0.0));
        Vec3 az = c.dirToWorld(new Vec3(0.0, 0.0, 1.0));
        if (ax.lengthSqr() < 1.0E-8 || ay.lengthSqr() < 1.0E-8 || az.lengthSqr() < 1.0E-8) {
            return null;
        }
        return new Vec3[] {ax.normalize(), ay.normalize(), az.normalize()};
    }

    /**
     * 19.12 (3): насколько повёрнутая коробка игрока (ровная относительно штуки c, ось axis), сдвинутая на dL
     * (в координатах c), залезла в блоки МИРА и в блоки СОСЕДНИХ штук Create (их проверяем в их координатах, где
     * наша коробка повёрнута на разницу поворотов). Наибольшая глубина. Свою штуку не считаем (её обрезка - отдельно).
     * How deep the player's turned box (straight relative to the contraption c, axis axis) shifted by dL (in the coordinates
     * of c) got into WORLD blocks and into blocks of NEIGHBOURING Create contraptions (these are checked in their
     * coordinates, where our box is turned by the difference of the rotations). The greatest depth. The own contraption is
     * not counted (its clipping is separate).
     */
    private static double maxPenetrationLocal(Player p, MovingSurface c, AABB box) {
        AABB local = box.deflate(1.0E-4);
        Vec3[] axes = alignedAxesWorld(c);
        if (axes == null) {
            return 0.0;
        }
        double[] half = {local.getXsize() * 0.5, local.getYsize() * 0.5, local.getZsize() * 0.5};
        Vec3 centre = c.toWorld(local.getCenter());
        double r = Math.sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2]);
        AABB area = new AABB(centre, centre).inflate(r + 0.01);
        double[] max = {0.0};
        // 20.12 (шаг 2): блоки мира - без заменённых «виртуальной» поверхностью (ступеньки наклонной ленты)
        // world blocks - without those replaced by a "virtual" surface (the steps of a sloped belt)
        MovingSurfaces.worldBoxes(p, area, bb -> max[0] = Math.max(max[0], obbPenetration(centre, axes, half, bb)));
        MovingSurfaces.find(p, area, other -> {
            if (other.equals(c) || !other.alignsHitbox() || !other.isValid()) {
                return;
            }
            Vec3 oc = other.toLocal(centre);
            Vec3 a0 = other.dirToLocal(axes[0]), a1 = other.dirToLocal(axes[1]), a2 = other.dirToLocal(axes[2]);
            if (a0.lengthSqr() < 1.0E-8 || a1.lengthSqr() < 1.0E-8 || a2.lengthSqr() < 1.0E-8) {
                return;
            }
            Vec3[] oa = {a0.normalize(), a1.normalize(), a2.normalize()};
            other.collectLocalBoxes(new AABB(oc, oc).inflate(r + 0.01),
                    bb -> max[0] = Math.max(max[0], obbPenetration(oc, oa, half, bb)));
        });
        return max[0];
    }

    /**
     * 19.12 (3): если повёрнутая коробка залезла в блоки мира - выдвинуть её по кратчайшему направлению наружу
     * (ось наименьшего перекрытия с самым глубоким блоком), не больше 0.2 за тик. Глубже 0.6 - не трогаем (ошибка).
     * If the turned box got into world blocks - move it out along the shortest direction outwards (the axis of the smallest
     * overlap with the deepest block), at most 0.2 per tick. Deeper than 0.6 - not touched (an error).
     */
    private static void pushOutOfWorld(Player p, ClimbState s, MovingSurface c, Direction axis) {
        Vec3[] axes = alignedAxesWorld(c);
        if (axes == null) {
            return;
        }
        double total = 0.0;
        for (int iter = 0; iter < 3; iter++) {
            AABB local = alignedLocalBox(p, c, axis).deflate(1.0E-4);
            double[] half = {local.getXsize() * 0.5, local.getYsize() * 0.5, local.getZsize() * 0.5};
            Vec3 centre = c.toWorld(local.getCenter());
            double r = Math.sqrt(half[0] * half[0] + half[1] * half[1] + half[2] * half[2]);
            AABB area = new AABB(centre, centre).inflate(r + 0.01);
            double[][] bestRef = {null};
            // 20.12 (шаг 2): блоки мира - без заменённых «виртуальной» поверхностью (ступеньки наклонной ленты)
            // world blocks - without those replaced by a "virtual" surface (the steps of a sloped belt)
            MovingSurfaces.worldBoxes(p, area, bb -> {
                double[] o = obbOverlap(centre, axes, half, bb);
                if (o != null && (bestRef[0] == null || o[0] > bestRef[0][0])) {
                    bestRef[0] = o;
                }
            });
            MovingSurface host = c.host();
            if (host != null) {
                // 26.12: наклонная лента на корабле - блоки корабля для неё то же, что блоки мира для ленты на земле
                // a sloped belt on a ship - the ship's blocks are for it what world blocks are for a belt on the ground
                Vec3 hc = host.toLocal(centre);
                Vec3[] ha = {host.dirToLocal(axes[0]), host.dirToLocal(axes[1]), host.dirToLocal(axes[2])};
                host.collectLocalBoxes(new AABB(hc, hc).inflate(r + 0.01), bb -> {
                    double[] o = obbOverlap(hc, ha, half, bb);
                    if (o != null && (bestRef[0] == null || o[0] > bestRef[0][0])) {
                        Vec3 out = host.dirToWorld(new Vec3(o[1], o[2], o[3]));
                        bestRef[0] = new double[] {o[0], out.x, out.y, out.z};
                    }
                });
            }
            double[] best = bestRef[0];
            if (best == null || best[0] < 0.003 || best[0] > 0.6) {
                break;
            }
            double step = Math.min(best[0], 0.2 - total);
            if (step <= 0.0) {
                break;
            }
            p.setPos(p.position().add(best[1] * step, best[2] * step, best[3] * step));
            total += step;
        }
        if (total > 0.0) {
            s.debugCarry = s.debugCarry + String.format(" | out of world blocks %.3f", total);
            // удержание на месте в этом тике не должно откатить выталкивание
            // holding in place must not roll back the pushing out in this tick
            s.worldPushTick = p.tickCount;
        }
    }

    /**
     * Перекрытие повёрнутой коробки с ровной bb: {глубина, направление наружу x, y, z} по оси наименьшего перекрытия
     * (направление - от bb к коробке), или null, если не пересекаются.
     * Overlap of a turned box with the straight bb: {depth, outward direction x, y, z} along the axis of the smallest
     * overlap (the direction is from bb to the box), or null if they do not intersect.
     */
    static double[] obbOverlap(Vec3 centre, Vec3[] axes, double[] half, AABB bb) {
        Vec3 bc = bb.getCenter();
        double[] bh = {bb.getXsize() * 0.5, bb.getYsize() * 0.5, bb.getZsize() * 0.5};
        Vec3[] world = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        Vec3 d = centre.subtract(bc);
        List<Vec3> tests = new ArrayList<>(15);
        java.util.Collections.addAll(tests, world);
        java.util.Collections.addAll(tests, axes);
        for (Vec3 a : axes) {
            for (Vec3 w : world) {
                Vec3 x = a.cross(w);
                if (x.lengthSqr() > 1.0E-10) {
                    tests.add(x.normalize());
                }
            }
        }
        double min = Double.MAX_VALUE;
        Vec3 dir = null;
        for (Vec3 l : tests) {
            double ra = half[0] * Math.abs(axes[0].dot(l)) + half[1] * Math.abs(axes[1].dot(l)) + half[2] * Math.abs(axes[2].dot(l));
            double rb = bh[0] * Math.abs(l.x) + bh[1] * Math.abs(l.y) + bh[2] * Math.abs(l.z);
            double dl = d.dot(l);
            double overlap = ra + rb - Math.abs(dl);
            if (overlap <= 0.0) {
                return null;
            }
            if (overlap < min) {
                min = overlap;
                dir = dl >= 0.0 ? l : l.scale(-1.0);
            }
        }
        return new double[] {min, dir.x, dir.y, dir.z};
    }

    /**
     * 20.12: скорость, которую прислал сервер (урон, отбрасывание: пакет движения сущности). Сервер не знает о лазании
     * и считает её по ванильному «низу» мира - на стене игрока тянуло вниз, будто он падает.
     * Пока свой игрок прилип (/climb): часть «от поверхности» и «в поверхность» не берём (своя остаётся),
     * сдвиг вдоль поверхности - вполовину и не больше 0.3 блока за тик. Иначе - null (ванильно).
     * Speed sent by the server (damage, knockback: an entity motion packet). The server does not know about climbing and
     * computes it by the vanilla "down" of the world - on a wall the player was pulled down as if falling. While the local
     * player is attached (/climb): the parts "away from the surface" and "into the surface" are not taken (his own remain),
     * the shift along the surface is halved and at most 0.3 of a block per tick. Otherwise - null (vanilla).
     */
    public static Vec3 filterServerMotion(Player p, Vec3 incoming) {
        if (!p.isLocalPlayer()) {
            return null;
        }
        ClimbState s = state(p);
        if (UnderFeet.handles(p) && incoming.lengthSqr() < 0.02 * 0.02) {
            // 22.12: урон без толчка (магма, огонь) - идём, как шли
            // damage without a push (magma, fire) - keep walking as before
            return p.getDeltaMovement();
        }
        if (!s.enabled || !s.attached || !physicsActive(p, s)) {
            return null;
        }
        Vec3 n = s.surfaceNormal;
        Vec3 along = incoming.subtract(n.scale(incoming.dot(n))).scale(0.5);
        double len = along.length();
        if (len > 0.3) {
            along = along.scale(0.3 / len);
        }
        if (along.lengthSqr() > 0.05 * 0.05) {
            // 21.12: настоящий удар (защита от отталкивания уже учтена сервером) - дать сдвинуться
            // a real hit (knockback resistance is already counted by the server) - let him be moved
            s.knockTicks = 10;
        }
        Vec3 cur = p.getDeltaMovement();
        return n.scale(cur.dot(n)).add(along);
    }

    /**
     * 19.12 (3): шаг игрока по штуке сам считает столкновения и с блоками мира, и с соседними штуками Create
     * (maxPenetration) - тогда Create не должен сталкивать его своими силами со штуками (они бы спорили).
     * The player's contraption step itself computes collisions both with world blocks and with neighbouring Create
     * contraptions (maxPenetration) - then Create must not collide him with contraptions by itself (they would argue).
     */
    public static boolean stepHandlesContraptions(Player p) {
        if (!p.isLocalPlayer()) {
            return false;
        }
        ClimbState s = state(p);
        // 26.12: и в прыжке с палубы - его тоже считаем сами (DeckJump)
        // and in a jump off a deck - we compute it ourselves too (DeckJump)
        return s.enabled && (alignedSurface(p) != null || DeckJump.flying(s));
    }

    /**
     * Насколько повёрнутая коробка залезла в ровную коробку bb (наименьшее перекрытие по разделяющим осям), 0 - не пересекаются.
     * How deep a turned box got into the straight box bb (the smallest overlap along the separating axes), 0 - they do not
     * intersect.
     */
    static double obbPenetration(Vec3 centre, Vec3[] axes, double[] half, AABB bb) {
        Vec3 bc = bb.getCenter();
        double[] bh = {bb.getXsize() * 0.5, bb.getYsize() * 0.5, bb.getZsize() * 0.5};
        Vec3[] world = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        Vec3 d = centre.subtract(bc);
        List<Vec3> tests = new ArrayList<>(15);
        java.util.Collections.addAll(tests, world);
        java.util.Collections.addAll(tests, axes);
        for (Vec3 a : axes) {
            for (Vec3 w : world) {
                Vec3 x = a.cross(w);
                if (x.lengthSqr() > 1.0E-10) {
                    tests.add(x.normalize());
                }
            }
        }
        double min = Double.MAX_VALUE;
        for (Vec3 l : tests) {
            double ra = half[0] * Math.abs(axes[0].dot(l)) + half[1] * Math.abs(axes[1].dot(l)) + half[2] * Math.abs(axes[2].dot(l));
            double rb = bh[0] * Math.abs(l.x) + bh[1] * Math.abs(l.y) + bh[2] * Math.abs(l.z);
            double overlap = ra + rb - Math.abs(d.dot(l));
            if (overlap <= 0.0) {
                return 0.0;
            }
            min = Math.min(min, overlap);
        }
        return min;
    }

    /**
     * Пересекается ли повёрнутая коробка (центр, три единичные оси, полуразмеры) с ровной коробкой bb
     * (теорема о разделяющей оси: оси bb, оси коробки и их попарные векторные произведения).
     * Whether a turned box (centre, three unit axes, half sizes) intersects the straight box bb (the separating axis
     * theorem: the axes of bb, the axes of the box and their pairwise cross products).
     */
    static boolean obbIntersects(Vec3 centre, Vec3[] axes, double[] half, AABB bb) {
        Vec3 bc = bb.getCenter();
        double[] bh = {bb.getXsize() * 0.5, bb.getYsize() * 0.5, bb.getZsize() * 0.5};
        Vec3[] world = {new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)};
        Vec3 d = centre.subtract(bc);
        List<Vec3> tests = new ArrayList<>(15);
        java.util.Collections.addAll(tests, world);
        java.util.Collections.addAll(tests, axes);
        for (Vec3 a : axes) {
            for (Vec3 w : world) {
                Vec3 x = a.cross(w);
                if (x.lengthSqr() > 1.0E-10) {
                    tests.add(x.normalize());
                }
            }
        }
        for (Vec3 l : tests) {
            double ra = half[0] * Math.abs(axes[0].dot(l)) + half[1] * Math.abs(axes[1].dot(l)) + half[2] * Math.abs(axes[2].dot(l));
            double rb = bh[0] * Math.abs(l.x) + bh[1] * Math.abs(l.y) + bh[2] * Math.abs(l.z);
            if (Math.abs(d.dot(l)) > ra + rb) {
                return false;
            }
        }
        return true;
    }

    /**
     * Порядок осей для столкновений по штуке: сначала ось нормали (прижаться к поверхности),
     * потом две оси вдоль неё - бóльшая скорость первой (как у ванили с X/Z).
     * Order of axes for collisions on a contraption: first the normal axis (press to the surface), then the two axes along
     * it - the greater speed first (as vanilla does with X/Z).
     */
    private static Direction.Axis[] axisOrder(Vec3 nL, Vec3 velL) {
        Direction.Axis na = Math.abs(nL.x) >= Math.abs(nL.y) && Math.abs(nL.x) >= Math.abs(nL.z) ? Direction.Axis.X
                : Math.abs(nL.y) >= Math.abs(nL.z) ? Direction.Axis.Y : Direction.Axis.Z;
        Direction.Axis o1, o2;
        switch (na) {
            case X -> { o1 = Direction.Axis.Y; o2 = Direction.Axis.Z; }
            case Y -> { o1 = Direction.Axis.X; o2 = Direction.Axis.Z; }
            default -> { o1 = Direction.Axis.X; o2 = Direction.Axis.Y; }
        }
        double v1 = Math.abs(o1.choose(velL.x, velL.y, velL.z)), v2 = Math.abs(o2.choose(velL.x, velL.y, velL.z));
        return v1 >= v2 ? new Direction.Axis[] {na, o1, o2} : new Direction.Axis[] {na, o2, o1};
    }

    /**
     * Ванильный шаг вверх, но вдоль нормали поверхности (поднять, сдвинуть, опустить).
     * Для стен и потолка: полублоки на стене, уступы капельника и т.п.
     * The vanilla step up, but along the surface normal (lift, move, lower). For walls and ceilings: slabs on a wall,
     * dripstone ledges and the like.
     */
    private static boolean tryLocalStep(Player p, Vec3 velocity, Vec3 n) {
        if (n.y > 0.999) {
            return false; // пол: ванильный шаг уже работает / floor: vanilla stepping already works
        }
        double vn = velocity.dot(n);
        Vec3 vt = velocity.subtract(n.scale(vn));
        if (vt.lengthSqr() < 1.0E-6) {
            return false;
        }
        Level level = p.level();
        AABB box = p.getBoundingBox();
        Vec3 plain = Entity.collideBoundingBox(p, vt, box, level, List.of());
        if (plain.distanceToSqr(vt) < 1.0E-7) {
            return false; // не упёрлись, обычное движение / not blocked, normal movement
        }
        double step = stepHeight(p);
        if (step <= 0.0) {
            return false;
        }
        Vec3 dir = vt.normalize();
        double plainProgress = plain.dot(dir);

        Vec3 lift = Entity.collideBoundingBox(p, n.scale(step), box, level, List.of());
        AABB lifted = box.move(lift);
        Vec3 side = Entity.collideBoundingBox(p, vt, lifted, level, List.of());
        AABB moved = lifted.move(side);
        double downDist = lift.length() + 0.02;
        Vec3 down = Entity.collideBoundingBox(p, n.scale(-downDist), moved, level, List.of());

        boolean landed = down.length() < downDist - 1.0E-4; // под нами снова что-то есть / something under us again
        Vec3 total = lift.add(side).add(down);
        if (!landed || total.dot(dir) <= plainProgress + 1.0E-3) {
            return false;
        }
        p.setPos(p.getX() + total.x, p.getY() + total.y, p.getZ() + total.z);
        return true;
    }

    /**
     * 26.12: ось вращения ленты Create, на которой игрок стоит в мире (не на постройке), или null. n - нормаль поверхности.
     * The axis of the Create belt the player stands on in the world (not on a structure), or null. n - the surface normal.
     */
    private static Vec3 beltAxisUnder(Player p, ClimbState s, Vec3 n) {
        if (!s.enabled || !s.attached || s.carrier != null || !SurfaceMotions.any()) {
            return null;
        }
        return beltAxis(p, nearestWorld(p, n));
    }

    /** Ось вращения ленты, которой принадлежит найденная поверхность c, или null. / The axis of the belt the found surface c belongs to, or null. */
    private static Vec3 beltAxis(Player p, Candidate c) {
        if (c == null || c.surface != null || !SurfaceMotions.any()) {
            return null;
        }
        BlockPos pos = MovingSurfaces.realBlock(p, BlockPos.containing(c.box.getCenter()));
        return pos == null ? null : SurfaceMotions.rollAxisAt(p, pos, p.level().getBlockState(pos));
    }

    /**
     * 26.12: ребро c - это торец ленты (а не боковина): с Shift через него можно перекатиться.
     * The edge c is the end of a belt (not its side): with Shift the player may roll over it.
     */
    private static boolean overBeltEnd(Player p, Candidate c) {
        Vec3 axis = beltAxis(p, c);
        return axis != null && Math.abs(c.normal.dot(axis)) < 0.35;
    }

    /**
     * 26.12: Shift на ленте: по ходу ленты и через торцы - свободно, вбок - только пока подошва остаётся на блоках.
     * Shift on a belt: along its run and over the ends - freely, sideways - only while the sole stays on blocks.
     */
    private static Vec3 holdBeltSides(Player p, Vec3 v, Vec3 n, Vec3 axis) {
        Vec3 side = axis.scale(v.dot(axis));
        if (side.lengthSqr() < 1.0E-10) {
            return v;
        }
        AABB box = footCube(p);
        AABB under = box.move(side).move(n.scale(-0.15 * (box.getXsize() / Config.CLIMB_BOX_SIZE)));
        return p.level().noCollision(p, under) ? v.subtract(side) : v;
    }

    /**
     * 26.12: то же на обычном полу, где игрока двигает ваниль (PlayerMixin, maybeBackOffFromEdge). null - не наш случай: работает
     * ванильная защита от падения.
     * The same on the ordinary floor, where vanilla moves the player (PlayerMixin, maybeBackOffFromEdge). null - not our case: the
     * vanilla protection from falling works.
     */
    public static Vec3 sneakOnFloorBelt(Player p, Vec3 movement) {
        if (!p.level().isClientSide || !p.isLocalPlayer() || !p.isShiftKeyDown() || !SurfaceMotions.any()) {
            return null;
        }
        ClimbState s = state(p);
        if (!physicsActive(p, s)) {
            return null;
        }
        Vec3 axis = beltAxisUnder(p, s, s.surfaceNormal);
        return axis == null ? null : holdBeltSides(p, movement, s.surfaceNormal, axis);
    }

    /**
     * Shift на стене/потолке: не сходить с края (ваниль делает это только на полу).
     * Оставляет ту часть движения, после которой под кубиком у ног всё ещё есть поверхность.
     * Shift on a wall or ceiling: do not step over an edge (vanilla does this only on the floor). Leaves the part of the
     * movement after which there is still a surface under the foot cube.
     */
    private static Vec3 backOffFromEdge(Player p, Vec3 v, Vec3 n) {
        double vn = v.dot(n);
        Vec3 vt = v.subtract(n.scale(vn));
        if (vt.lengthSqr() < 1.0E-10) {
            return v;
        }
        AABB box = footCube(p);
        Vec3 probeDown = n.scale(-0.15 * (box.getXsize() / Config.CLIMB_BOX_SIZE));
        // 22.12: на низкую ступеньку сойти можно и на Shift (как в ванилле) - смотрим вниз на высоту шага
        // a low step can be stepped onto with Shift too (as in vanilla) - look down by the step height
        Vec3 stepDown = state(p).carrier == null && isFace(n) ? n.scale(-stepHeight(p)) : null;
        Vec3[] options = {
                vt,
                new Vec3(0.0, vt.y, vt.z), new Vec3(vt.x, 0.0, vt.z), new Vec3(vt.x, vt.y, 0.0),
                new Vec3(vt.x, 0.0, 0.0), new Vec3(0.0, vt.y, 0.0), new Vec3(0.0, 0.0, vt.z)
        };
        for (Vec3 o : options) {
            if (o.lengthSqr() < 1.0E-10) {
                continue;
            }
            AABB under = box.move(o).move(probeDown);
            if (!p.level().noCollision(p, under) || MovingSurfaces.touchesJoint(p, under)
                    || (stepDown != null && !p.level().noCollision(p, box.move(o).deflate(1.0E-4).expandTowards(stepDown)))) {
                return o.add(n.scale(vn));
            }
        }
        return n.scale(vn);
    }

    /**
     * Прыжок от стены/потолка вдоль нормали. Возвращает true, если ванильный прыжок пропустить.
     * Не отталкивает: на полу (там ваниль), с мёда, в лестнице/лианах, первые тики после выхода из воды/лавы.
     * A jump off a wall or ceiling along the normal. Returns true if the vanilla jump must be skipped. Does not push off: on
     * the floor (vanilla works there), from honey, in ladders/vines, in the first ticks after leaving water or lava.
     */
    public static boolean tryJump(Player p, float power) {
        ClimbState s = state(p);
        if (!physicsActive(p, s) || !s.attached) {
            return false;
        }
        Vec3 n = s.surfaceNormal;
        if (!s.hasCustomGravity() && n.y > 0.999 && s.standsStraight()) {
            s.jumpCooldown = 2;
            if (DeckJump.start(p, s)) {
                // 26.12: ровная палуба корабля. Отцепиться сразу, иначе наш шаг в этом же тике погасил бы скорость прыжка
                // a level ship deck. Let go at once, otherwise our step would cancel the jump speed in this very tick
                s.attached = false;
                s.jumpCooldown = Settings.jumpCooldown();
                p.setDeltaMovement(p.getDeltaMovement().add(s.deckThrow.x, 0.0, s.deckThrow.z));
            }
            return false; // пол: ванильный прыжок / floor: vanilla jump
        }
        if (power <= 1.0E-5F) {
            return true;
        }
        if (s.noPushOffTicks > 0) {
            // только что вылез из воды или лавы, пробел ещё зажат: не падать обратно
            // just climbed out of water/lava with space still held: do not fall back in
            return true;
        }
        Level level = p.level();
        BlockPos support = s.carrier == null && isFace(n) ? UnderFeet.find(p, Direction.getNearest(n.x, n.y, n.z)) : null;
        if (support == null) {
            support = BlockPos.containing(anchor(p).subtract(n.scale(p.getBbWidth() * 0.5 + 0.25)));
        }
        if (level.getBlockState(support).getBlock().getJumpFactor() < 0.6F) {
            // мёд: прилип к нему, как в ванилле на полу, где почти не прыгнуть
            // honey: stuck to it, like vanilla on the floor where you can barely jump
            return true;
        }
        if (p.onClimbable()) {
            // в лестнице, лианах, лесах: в ванилле пробел значит «лезть вверх», поэтому от поверхности не отталкиваемся
            // (иначе игрок падал в лианы, залезал обратно, снова прилипал... по кругу)
            // in a ladder / vines / scaffolding: space means "climb" in vanilla, so do not push off the surface
            // (pushing off here made the player drop into the vines, climb back, stick again... in a loop)
            return true;
        }
        Vec3 v = p.getDeltaMovement();
        Vec3 tangential = v.subtract(n.scale(v.dot(n)));
        Vec3 jump = tangential.add(n.scale(power));
        if (p.isSprinting()) {
            Vector3f fwd = localInput(0.0, 1.0, p.getYRot());
            s.moveFrame().transform(fwd);
            jump = jump.add(fwd.x * 0.2, fwd.y * 0.2, fwd.z * 0.2);
        }
        boolean deck = n.y >= WallJump.FLOOR && DeckJump.start(p, s); // 26.12: прыжок с палубы корабля / a jump off a ship's deck
        if (deck) {
            // толкаемся от палубы по наклону тела (так просил автор; ровно вверх, как в 0.9.16, выглядело поправкой на наклон)
            // и, если палуба быстро вращается, добавляем скорость отбрасывания
            // we push off the deck along the tilt of the body (the author's wish; straight up, as in 0.9.16, looked like a
            // correction for the tilt) and, if the deck spins fast, add the throw speed
            jump = jump.add(s.deckThrow);
        }
        p.setDeltaMovement(jump);
        p.hasImpulse = true;
        if (s.carrier != null && !deck) {
            // прыжок от движущейся структуры: несколько тиков следим, чтобы игрока не «выстреливало» (см. watchDetach)
            // a jump off a moving structure: watch for several ticks that the player is not "launched" (see watchDetach)
            s.detachTicks = Settings.detachWatchTicks();
            s.detachNormal = n;
            s.detachPower = power;
            // Sable: снять привязку к кораблю, иначе он сам тащит игрока ещё несколько тиков
            // Sable: remove the binding to the ship, otherwise it drags the player itself for several more ticks
            s.carrier.releasePlayer(p);
        }
        WallJump.start(s, n);
        s.jumpCooldown = Settings.jumpCooldown();
        s.attached = false;
        s.lockedTarget = null;
        CommonHooks.onLivingJump(p);
        return true;
    }

    /**
     * Толчок ветра слабее этого (блоков за тик, от поверхности) не отцепляет.
     * A wind push weaker than this (blocks per tick, away from the surface) does not detach.
     */
    private static final double BLOW_OFF = 0.2;

    /**
     * 31.12: заряд ветра отрывает от стены и потолка (клиент, сразу после того как игра прибавила толчок knock к скорости).
     * Пока игрок прилип, tryTravel поворачивает скорость «от поверхности» вдоль неё, и ветер не мог его оторвать. Отцепляем так
     * же, как прыжок (tryJump), но со скоростью толчка. На обычном полу всё делает ваниль.
     * A wind charge tears the player off walls and ceilings (client, right after the game has added the push knock to the
     * speed). While he is attached, tryTravel turns the speed "away from the surface" along it, and wind could not tear him off.
     * We detach him the same way as a jump (tryJump), but with the speed of the push. On an ordinary floor vanilla does it all.
     */
    public static void blowOff(Player p, Vec3 knock) {
        ClimbState s = state(p);
        if (!s.attached || !physicsActive(p, s)) {
            return;
        }
        Vec3 n = s.surfaceNormal;
        if (knock.dot(n) < BLOW_OFF) {
            return; // толкает вдоль поверхности или в неё / pushes along the surface or into it
        }
        if (s.carrier == null && !s.hasCustomGravity() && n.y > 0.999 && s.standsStraight()) {
            return;
        }
        Vec3 v = p.getDeltaMovement();
        double into = v.subtract(knock).dot(n);
        if (into < 0.0) {
            v = v.subtract(n.scale(into)); // прижатие к стене не должно съедать толчок / pressing to the wall must not eat the push
        }
        boolean deck = n.y >= WallJump.FLOOR && DeckJump.start(p, s);
        if (deck) {
            v = v.add(s.deckThrow);
        }
        p.setDeltaMovement(v);
        p.hasImpulse = true;
        p.setOnGround(false);
        if (s.carrier != null && !deck) {
            s.detachTicks = Settings.detachWatchTicks();
            s.detachNormal = n;
            s.detachPower = (float) v.dot(n);
            s.carrier.releasePlayer(p);
        }
        WallJump.start(s, n);
        s.jumpCooldown = Settings.jumpCooldown();
        s.attached = false;
        s.lockedTarget = null;
        s.lockTicks = 0;
    }

    /**
     * Блок для проверки «я в лестнице/лианах»: при повёрнутом хитбоксе точка ног лежит на стене,
     * поэтому проверяем блок у кубика ног.
     * The block for the check "am I in a ladder/vines": with a turned hitbox the feet point lies on the wall, so the block
     * at the foot cube is checked.
     */
    public static BlockPos climbCheckPos(Player p) {
        ClimbState s = state(p);
        if (s.boxAxis == Direction.UP) {
            return null;
        }
        return BlockPos.containing(anchor(p));
    }

    private static final ThreadLocal<Boolean> RAW_STEP = ThreadLocal.withInitial(() -> false);

    /**
     * Реальная высота шага с учётом Pehkui (он масштабирует maxUpStep, а не атрибут),
     * но без нашего запрета ванильного шага на стенах.
     * The real step height with Pehkui counted (it scales maxUpStep, not the attribute), but without our ban on the vanilla
     * step on walls.
     */
    public static double stepHeight(Player p) {
        RAW_STEP.set(true);
        try {
            return p.maxUpStep();
        } finally {
            RAW_STEP.set(false);
        }
    }

    /**
     * Запретить ванильный шаг вверх (он работает только по вертикали мира) на стенах и потолке.
     * Forbid the vanilla step up (it works only along the world's vertical) on walls and ceilings.
     */
    public static boolean blocksStepUp(Player p) {
        if (RAW_STEP.get()) {
            return false;
        }
        ClimbState s = state(p);
        return s.active() && (!s.standsStraight() || s.surfaceNormal.y < 0.999);
    }

    /**
     * Ваниль применяет замедление блоков (мёд) только к X/Z мира; на стенах применяем сами.
     * Vanilla applies block slowdown (honey) only to the world's X/Z; on walls we apply it ourselves.
     */
    public static boolean overridesSpeedFactor(Player p) {
        ClimbState s = state(p);
        return s.active() && s.attached && (!s.standsStraight() || s.surfaceNormal.y < 0.999);
    }


    /**
     * Ванильная защита Shift от падения с края имеет смысл только на полу.
     * The vanilla sneaking protection from falling over an edge makes sense only on the floor.
     */
    public static boolean blocksEdgeBackOff(Player p) {
        ClimbState s = state(p);
        return s.active() && (!s.standsStraight() || s.surfaceNormal.y < 0.999);
    }

    // ------------------------------------------------------------------------------------------
    // взгляд, глаза и помощники отрисовки
    // view / eyes / rendering helpers

    /**
     * Рамка для отрисовки модели/камеры или null, если всё как в ванилле.
     * The frame for drawing the model and the camera, or null if everything is as in vanilla.
     */
    public static Quaternionf renderFrame(Player p, float partialTick) {
        ClimbState s = state(p);
        if (!s.isVisualActive() || (s.isFrameUpright() && s.boxAxis == Direction.UP)) {
            return null;
        }
        return renderFrameAny(p, s, partialTick);
    }

    /**
     * Настоящая позиция глаз: центр кубика у ног + «верх» рамки * высота глаз. Null - ванильная.
     * The real eye position: the foot cube centre + the frame's "up" * the eye height. Null - vanilla.
     */
    public static Vec3 eyePosition(Player p, float partialTick) {
        ClimbState s = state(p);
        if (!s.isVisualActive()) {
            return null;
        }
        Vec3 a;
        float eye;
        Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F);
        if (partialTick >= 1.0F) {
            a = anchor(p).add(WallJump.turnOffset(s, s.up(), 1.0F));
            eye = s.eyeOffset;
            s.frame.transform(up);
        } else {
            a = anchorLerp(p, partialTick);
            eye = Mth.lerp(partialTick, s.prevEyeOffset, s.eyeOffset);
            renderFrameAny(p, s, partialTick).transform(up);
        }
        eye -= surfaceDropFor(p, up, p.getBbWidth() * 0.5F, partialTick);
        return new Vec3(a.x + up.x * eye, a.y + up.y * eye, a.z + up.z * eye);
    }

    /**
     * На наклонной поверхности (повёрнутая штука, обход ребра) осевой хитбокс касается её только углом,
     * и центр кубика у ног оказывается дальше от поверхности, чем полширины. На сколько дальше -
     * на столько опускаем модель и камеру вдоль «верха», чтобы ноги стояли на поверхности, а не висели в воздухе.
     * up - единичный «верх» в мире, half - полширины хитбокса. На ровной стене/полу/потолке 0.
     * На постройке с повёрнутым хитбоксом считать через surfaceDropFor («верх» в её координатах).
     *
     * On a tilted surface (a turned contraption, going around an edge) the axis-aligned hitbox touches it only with a
     * corner, and the foot cube centre is farther from the surface than half the width. By how much farther - by that much
     * the model and the camera are lowered along "up", so that the feet stand on the surface and do not hang in the air. up
     * - the unit "up" in the world, half - half the hitbox width. On a straight wall, floor or ceiling it is 0. On a
     * structure with the turned hitbox use surfaceDropFor ("up" in its coordinates).
     */
    public static float surfaceDrop(Vector3f up, float half) {
        return half * (Math.abs(up.x) + Math.abs(up.y) + Math.abs(up.z) - 1.0F);
    }

    /**
     * Ванильное направление взгляда по локальным углам, повёрнутое рамкой в мир. Null - ванильное.
     * The vanilla look direction by local angles, turned by the frame to the world. Null - vanilla.
     */
    public static Vec3 viewVector(Player p, float xRot, float yRot) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.frame)) {
            return null;
        }
        float f = xRot * DEG;
        float f1 = -yRot * DEG;
        float f2 = Mth.cos(f1);
        float f3 = Mth.sin(f1);
        float f4 = Mth.cos(f);
        float f5 = Mth.sin(f);
        Vector3f v = new Vector3f(f3 * f4, -f5, f2 * f4);
        s.frame.transform(v);
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Мировой угол поворота для установки блоков (таблички, кровати, сундуки, ступеньки) по настоящему
     * взгляду. Если смотришь строго вверх/вниз - по направлению тела на поверхности. Null - ванильный.
     * The world rotation angle for placing blocks (signs, beds, chests, stairs) by the real look. When looking straight up
     * or down - by the body direction on the surface. Null - vanilla.
     */
    public static Float placementYaw(Player p) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.frame)) {
            return null;
        }
        Vec3 v = p.getViewVector(1.0F);
        if (v.x * v.x + v.z * v.z < 0.01) {
            Vector3f f = localInput(0.0, 1.0, p.getYRot());
            s.frame.transform(f);
            if (f.x * f.x + f.z * f.z < 1.0E-4F) {
                // и когда взгляд строго вверх или вниз (например, на стене смотришь вдоль неё): берём «верх» рамки
                // facing straight up/down too (e.g. on a wall looking along it): use the frame's up instead
                Vector3f u = s.frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
                f.set(-u.x, 0.0F, -u.z);
            }
            v = new Vec3(f.x, 0.0, f.z);
        }
        return (float) (Mth.atan2(-v.x, v.z) * Mth.RAD_TO_DEG);
    }

    /**
     * Снаряды в ванилле стартуют из «X/Z ног + высота глаз» - на стене это внутри стены.
     * Ставим их к настоящим глазам, чуть ниже по «верху» игрока.
     * Projectiles in vanilla start from "feet X/Z + eye height" - on a wall this is inside the wall. We put them at the real
     * eyes, slightly lower along the player's "up".
     */
    public static void placeAtEyes(net.minecraft.world.entity.Entity projectile, net.minecraft.world.entity.Entity shooter) {
        if (!(shooter instanceof Player p)) {
            Direction mobUp = shooter == null ? null : com.catstope.gravityclimb.zone.VehicleGravity.up(shooter);
            if (mobUp != null) { // 25.12: моб на стене стреляет от своих глаз / a mob on a wall shoots from its own eyes
                projectile.setPos(shooter.getEyePosition().subtract(axisVec(mobUp).scale(0.1)));
                projectile.setOldPosAndRot();
            }
            return;
        }
        Vec3 up = localToWorld(p, 0.0, 1.0, 0.0);
        if (up == null) {
            return;
        }
        Vec3 eye = p.getEyePosition();
        projectile.setPos(eye.x - up.x * 0.1, eye.y - up.y * 0.1, eye.z - up.z * 0.1);
        projectile.setOldPosAndRot();
    }

    /**
     * Повернуть направление из локальной рамки игрока в мир (null, если рамка не повёрнута).
     * Turn a direction from the player's local frame to the world (null if the frame is not turned).
     */
    public static Vec3 localToWorld(Player p, double x, double y, double z) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.frame)) {
            return null;
        }
        Vector3f v = s.frame.transform(new Vector3f((float) x, (float) y, (float) z));
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * 31.12: направление из мира - в локальную рамку игрока (null, если рамка не повёрнута). Обратное к localToWorld.
     * A direction from the world to the player's local frame (null if the frame is not turned). The reverse of localToWorld.
     */
    public static Vec3 worldToLocal(Player p, Vec3 world) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.frame)) {
            return null;
        }
        Vector3f v = s.frame.transformInverse(new Vector3f((float) world.x, (float) world.y, (float) world.z));
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Куда повернуть тело: по движению, измеренному вдоль поверхности (ваниль берёт X/Z мира).
     * Where to turn the body: by the movement measured along the surface (vanilla takes the world's X/Z).
     */
    public static float localBodyYaw(Player p, float vanilla) {
        ClimbState s = state(p);
        if (ClimbState.isIdentity(s.frame) && ClimbState.isIdentity(s.bodyTilt) && s.ownStepTick != p.tickCount) {
            return vanilla; // 26.12: на ровной палубе корабля - по своему шагу, а не по ходу корабля / on a level ship deck - by one's own step, not by the ship's run
        }
        // 21.12: лента везёт - тело к её ходу не разворачиваем
        // a belt carries him - the body is not turned along its run
        Vec3 ride = rideThisTick(p, s);
        Vector3f d = new Vector3f((float) (p.getX() - p.xo - ride.x), (float) (p.getY() - p.yo - ride.y),
                (float) (p.getZ() - p.zo - ride.z));
        s.moveFrame().conjugate().transform(d);
        float lenSq = d.x * d.x + d.z * d.z;
        float result = p.yBodyRot;
        if (lenSq > 0.0025F) {
            float moveYaw = (float) Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG - 90.0F;
            float diff = Mth.abs(Mth.wrapDegrees(p.getYRot()) - moveYaw);
            result = (95.0F < diff && diff < 265.0F) ? moveYaw - 180.0F : moveYaw;
        }
        if (p.attackAnim > 0.0F) {
            result = p.getYRot();
        }
        return result;
    }
}
