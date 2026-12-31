package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.Settings;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Прыжок со стены или потолка при /climb (23.12). Только свой игрок на клиенте.
 *
 * Простыми словами: спрыгнув, игрок НЕ переворачивается в воздухе - летит в том же положении, в каком стоял, а тянет его
 * как обычно (вниз или по своей гравитации). Коснулся чего-нибудь любой частью тела - переворачивается ногами к этой
 * поверхности и встаёт на неё: другая стена - прилип, пол - стоит ровно. Элитры, вода, лестница, лиана, выключенный
 * /climb - обычное положение сразу.
 *
 * Почему касание ловим всем телом: летя на соседнюю стену, игрок движется ГОЛОВОЙ вперёд, а поверхности мод ищет только
 * у ног. Ноги в этот момент ещё в 1.2 блока от стены.
 *
 * Jump off a wall or ceiling with /climb. Only the local player on the client.
 *
 * In plain words: having jumped off, the player does NOT turn over in the air - he flies in the same pose he stood in, and
 * is pulled as usual (down or by his own gravity). When any part of his body touches something, he turns his feet to that
 * surface and stands on it: another wall - attached, the floor - standing straight. Elytra, water, a ladder, a vine, /climb
 * turned off - the normal pose at once.
 *
 * Why the whole body is used to catch the touch: flying to the neighbouring wall, the player moves HEAD first, while the mod
 * looks for surfaces only at the feet. At that moment the feet are still 1.2 blocks away from the wall.
 */
public final class WallJump {
    private WallJump() {}

    /**
     * Скорость, с которой надо упереться в поверхность, чтобы за неё ухватиться (меньше - просто скользим мимо).
     * The speed of running into a surface needed to grab it (less - we just slide past).
     */
    private static final double MIN_HIT = 0.01;
    /**
     * Нормаль, наклонённая от «верха» не больше этого (косинус угла), - «пол»: с него прыжок обычный.
     * A normal tilted from "up" by no more than this (the cosine of the angle) is a "floor": a jump off it is ordinary.
     */
    static final double FLOOR = 0.6;
    /**
     * Сколько тиков после прыжка с борта корабля можно выходить из его блоков (см. moveClear).
     * For how many ticks after a jump off a ship's side the player may get out of its blocks (see moveClear).
     */
    private static final int CLEAR_TICKS = 3;
    /**
     * Сколько тиков плавно ведём картинку после переворота и сколько последних из них она затухает.
     * For how many ticks the picture is moved smoothly after a flip, and during how many of the last ones it fades out.
     */
    private static final int TURN_TICKS = 24, TURN_FADE = 5;

    /**
     * Прыжок от поверхности с нормалью n: запомнить положение тела. С «пола» и пологого склона - обычный прыжок.
     * A jump off a surface with the normal n: remember the pose. From the "floor" and gentle slopes - an ordinary jump.
     */
    static void start(ClimbState s, Vec3 n) {
        s.keepUp = null;
        if (Settings.keepPoseAfterJump() && s.enabled && n.dot(s.gravityUp()) < FLOOR) {
            // с ребра блока - по оси хитбокса, с наклонной постройки - как стоял
            // from a block edge - along the hitbox axis, from a tilted structure - as he stood
            s.keepUp = s.carrier == null ? ClimbLogic.axisVec(s.boxAxis) : n;
            s.jumpedFrom = n;
            s.clearTicks = s.carrier != null && s.carrier.collidesNatively() && ClimbLogic.turnsHitbox(s, s.carrier) ? CLEAR_TICKS : 0;
        }
    }

    /**
     * 26.12: первые тики после прыжка с борта корабля (Sable). Пока игрок висел, его держала повёрнутая коробка, а обычная,
     * ровная по миру, наполовину сидит в блоках корабля. Ванильное движение отдало бы её столкновениям Sable, и они не пускали:
     * с вращающейся штуки нельзя было отцепиться, мод принимал её же за новую стену и хватался снова (автор, 0.9.15).
     * Поэтому, пока обычная коробка задевает корабль (не дольше CLEAR_TICKS), двигаемся сами и сталкиваемся только с миром.
     * Возвращает, насколько сдвинулись, или null - обычная коробка уже свободна, дальше ванильное движение.
     *
     * The first ticks after a jump off a (Sable) ship's side. While the player hung, he was held by the turned box, and the
     * ordinary, world-straight one is half inside the ship's blocks. Vanilla movement would hand it to Sable's collisions, and
     * they did not let go: it was impossible to leave a spinning structure, the mod took it for a new wall and grabbed it again
     * (the author, 0.9.15). So while the ordinary box touches the ship (no longer than CLEAR_TICKS), we move by ourselves and
     * collide only with the world. Returns how far we moved, or null - the ordinary box is already free, vanilla movement goes on.
     */
    static Vec3 moveClear(Player p, ClimbState s, Vec3 v) {
        if (s.clearTicks <= 0 || s.keepUp == null) {
            s.clearTicks = 0;
            return null;
        }
        AABB box = p.getBoundingBox();
        if (s.clearTicks < CLEAR_TICKS && !MovingSurfaces.intersectsAny(p, box.expandTowards(v))) {
            s.clearTicks = 0;
            return null;
        }
        s.clearTicks--;
        Vec3 moved = net.minecraft.world.entity.Entity.collideBoundingBox(p, v, box, p.level(), java.util.List.of());
        p.setPos(p.position().add(moved));
        boolean x = Math.abs(moved.x - v.x) > 1.0E-7, y = Math.abs(moved.y - v.y) > 1.0E-7, z = Math.abs(moved.z - v.z) > 1.0E-7;
        p.horizontalCollision = x || z;
        p.verticalCollision = y;
        p.verticalCollisionBelow = y && v.y < 0.0;
        p.setDeltaMovement(x ? 0.0 : v.x, y ? 0.0 : v.y, z ? 0.0 : v.z);
        return moved;
    }

    /**
     * Летит ли игрок сейчас в положении, в котором прыгнул.
     * Whether the player is now flying in the pose he jumped in.
     */
    static boolean flying(ClimbState s) {
        return s.keepUp != null;
    }

    /**
     * Каждый тик до поиска поверхности: не пора ли вернуться в обычное положение.
     * Every tick before the surface search: whether it is time to return to the normal pose.
     */
    static void check(Player p, ClimbState s, boolean physics) {
        if (s.keepUp != null && (!physics || !s.enabled || p.isInWater() || p.isInLava() || p.onClimbable())) {
            s.keepUp = null;
        }
    }

    /**
     * Можно ли в полёте ухватиться ногами за поверхность с нормалью n. Пауза после прыжка действует только на ту, с которой
     * прыгнули; остальные в это время берём, если летим к ним (иначе, прыгнув в углу, сразу прилип бы к соседней стене).
     * Whether a surface with the normal n can be grabbed with the feet in flight. The pause after a jump applies only to the
     * surface jumped from; others can be taken meanwhile if we fly towards them (otherwise, jumping in a corner, the player
     * would stick to the neighbouring wall at once).
     */
    static boolean canGrab(Player p, ClimbState s, Vec3 n) {
        double away = p.getDeltaMovement().dot(n);
        if (s.jumpCooldown > 0) {
            return n.dot(s.jumpedFrom) < 0.5 && away < -0.02;
        }
        return away < 1.0E-3;
    }

    /**
     * Управление в воздухе. Обычно - вдоль «пола» по направлению взгляда. На стене «вперёд» смотрит вверх или вниз по миру
     * и вдоль пола ничего не даёт - тогда «вперёд» туда, куда игрок смотрит на самом деле (на соседнюю стену).
     * Control in the air. Usually along the "floor" in the look direction. On a wall "forward" points up or down the world
     * and gives nothing along the floor - then "forward" is where the player really looks (at the neighbouring wall).
     */
    static Vec3 airControl(Player p, ClimbState s, Vec3 input, float speed, Vec3 up) {
        double lenSq = input.lengthSqr();
        if (lenSq < 1.0E-7) {
            return Vec3.ZERO;
        }
        Vec3 in = lenSq > 1.0 ? input.normalize() : input;
        Vec3 forward = along(world(s, ClimbLogic.localInput(0.0, 1.0, p.getYRot())), up);
        if (forward.lengthSqr() < 0.25) {
            forward = along(p.getLookAngle(), up);
        }
        Vec3 side = along(world(s, ClimbLogic.localInput(1.0, 0.0, p.getYRot())), up);
        return unit(forward).scale(in.z * speed).add(unit(side).scale(in.x * speed));
    }

    private static Vec3 world(ClimbState s, Vector3f v) {
        s.moveFrame().transform(v);
        return new Vec3(v.x, v.y, v.z);
    }

    private static Vec3 along(Vec3 v, Vec3 up) {
        return v.subtract(up.scale(v.dot(up)));
    }

    private static Vec3 unit(Vec3 v) {
        return v.lengthSqr() < 0.01 ? Vec3.ZERO : v.normalize();
    }

    /**
     * После шага в воздухе: упёрлось ли тело во что-нибудь. asked - куда хотел сдвинуться, moved - куда сдвинулся.
     * bounced - слизь подбросила: тело выпрямляем, но за поверхность не держимся.
     * After a step in the air: whether the body ran into something. asked - where it wanted to move, moved - where it moved.
     * bounced - slime tossed the player: straighten the body, but do not hold on to the surface.
     */
    static void touch(Player p, ClimbState s, Vec3 asked, Vec3 moved, boolean bounced) {
        if (s.keepUp == null || !(p.horizontalCollision || p.verticalCollision)) {
            return;
        }
        Direction floor = s.gravity.getOpposite();
        Direction hit = null;
        double most = MIN_HIT;
        for (Direction d : Direction.values()) {
            Vec3 n = ClimbLogic.axisVec(d);
            // с какой скоростью летел в поверхность с нормалью d
            // at what speed it flew into the surface with the normal d
            double into = -asked.dot(n);
            double lost = into + moved.dot(n);        // сколько из этого съела поверхность / how much of it the surface took
            if (into <= 0.0 || lost <= MIN_HIT || (s.jumpCooldown > 0 && n.dot(s.jumpedFrom) > 0.9)) {
                continue;
            }
            if (d == floor) {
                hit = d; // приземлился - это важнее стены, которой задел заодно / landed - this matters more than a wall touched along the way
                break;
            }
            if (lost > most) {
                most = lost;
                hit = d;
            }
        }
        if (hit == null) {
            return;
        }
        boolean turned = turnFeetTo(p, s, hit);
        if (!turned && hit != floor) {
            // за это не удержаться (узкий выступ, нет места) - летим дальше как летели
            // cannot hold on to this (a narrow ledge, no room) - keep flying as before
            return;
        }
        s.keepUp = null;
        if (!bounced) {
            s.jumpCooldown = 0;
            s.landTicks = 20; // не поместился сразу - пробуем встать ещё секунду / did not fit at once - keep trying to stand up for another second
            if (hit == floor) {
                p.setOnGround(true); // урон от падения считает сервер, увидев «на земле» / the server computes fall damage when it sees "on ground"
            }
        }
    }

    /**
     * Перевернуть тело ногами к поверхности с нормалью up, которой оно коснулось. Ноги ставим напротив той части тела, под
     * которой есть опора: ноги, середина, голова. Возвращает false, если опоры или места нет.
     * Turn the body feet first to the surface with the normal up that it touched. The feet are put opposite the part of the
     * body that has support: feet, middle, head. Returns false if there is no support or no room.
     */
    static boolean turnFeetTo(Player p, ClimbState s, Direction up) {
        double w = p.getBbWidth(), h = p.getBbHeight();
        Vec3 n = ClimbLogic.axisVec(up);
        Vec3 anchor = ClimbLogic.anchor(p);
        AABB body = p.getBoundingBox();
        boolean positive = up.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        // плоскость поверхности: грань тела, которой оно касается
        // the plane of the surface: the face of the body it touches
        double plane = positive ? body.min(up.getAxis()) : body.max(up.getAxis());
        double feetAlong = plane * (positive ? 1.0 : -1.0);
        Vec3 bodyAxis = ClimbLogic.axisVec(s.boxAxis);
        double far = Math.max(h - w, 0.0);
        for (double part : new double[] {0.0, 0.5, 1.0}) {
            Vec3 c = anchor.add(bodyAxis.scale(far * part));
            Vec3 feet = c.add(n.scale(feetAlong - c.dot(n)));
            AABB sole = ClimbLogic.orientedBox(feet, up, w, w).deflate(1.0E-4 * w).move(n.scale(-0.05 * w));
            if (MovingSurfaces.noWorldCollision(p, sole) && !MovingSurfaces.intersectsAny(p, sole)) {
                continue; // под этой частью тела пусто / nothing under this part of the body
            }
            AABB box = ClimbLogic.orientedBox(feet, up, w, h).deflate(1.0E-6);
            if (!MovingSurfaces.noWorldCollision(p, box) || MovingSurfaces.intersectsAny(p, box.deflate(w * 0.25))) {
                continue; // не помещается / does not fit
            }
            place(p, s, up, feet, anchor);
            return true;
        }
        return false;
    }

    /**
     * Поставить хитбокс и запомнить, откуда вести картинку (без этого камера прыгнула бы на 1.2 блока).
     * Put the hitbox in place and remember where the picture moves from (without this the camera would jump by 1.2 blocks).
     */
    private static void place(Player p, ClimbState s, Direction axis, Vec3 feet, Vec3 oldAnchor) {
        Vec3 shown = oldAnchor.add(turnOffset(s, s.up(), 1.0F)); // если прошлый переворот ещё не закончился / if the previous flip has not ended yet
        Vec3 d = feet.subtract(p.position());
        s.boxAxis = axis;
        p.setPos(feet);
        p.xo += d.x;
        p.yo += d.y;
        p.zo += d.z;
        p.xOld += d.x;
        p.yOld += d.y;
        p.zOld += d.z;
        Vec3 up = s.up();
        s.turnAxis = ClimbLogic.axisVec(axis);
        s.turnAngle = angle(up, s.turnAxis);
        s.turnRadius = Math.max(p.getBbHeight() - p.getBbWidth(), 0.0F) * 0.5;
        // картинка крутится вокруг середины тела (первое слагаемое), остаток сдвига затухает вместе с поворотом
        // the picture turns around the middle of the body (the first term), the rest of the shift fades together with the
        // turn
        s.turnRest = shown.subtract(ClimbLogic.anchor(p)).subtract(s.turnAxis.subtract(up).scale(s.turnRadius));
        s.turnTicks = TURN_TICKS;
    }

    private static double angle(Vec3 a, Vec3 b) {
        return Math.acos(Mth.clamp(a.dot(b), -1.0, 1.0));
    }

    /**
     * Начало тика: счётчик картинки.
     * Start of a tick: the picture counter.
     */
    static void tick(ClimbState s) {
        if (s.turnTicks > 0) {
            s.turnTicks--;
        }
    }

    /**
     * Насколько сдвинуть картинку (модель и камеру) от настоящего кубика у ног, пока тело переворачивается.
     * up - «верх» рамки на этот кадр, pt - доля тика. Физику не меняет.
     * How far to shift the picture (model and camera) from the real foot cube while the body is turning over. up - the
     * frame's "up" for this frame, pt - the tick fraction. Does not change the physics.
     */
    static Vec3 turnOffset(ClimbState s, Vec3 up, float pt) {
        double left = s.turnTicks - pt + 1.0;
        if (s.turnTicks <= 0 || s.turnAxis == null || s.turnAngle < 0.01) {
            return Vec3.ZERO;
        }
        double fade = Mth.clamp((left - 1.0) / TURN_FADE, 0.0, 1.0);
        double rest = Mth.clamp(angle(up, s.turnAxis) / s.turnAngle, 0.0, 1.0);
        return s.turnAxis.subtract(up).scale(s.turnRadius).add(s.turnRest.scale(rest)).scale(fade);
    }

    /**
     * То же для кадра между тиками (отрисовка модели и камеры).
     * The same for a frame between ticks (drawing the model and the camera).
     */
    public static Vec3 turnOffset(Player p, float pt) {
        ClimbState s = ClimbLogic.state(p);
        if (s.turnTicks <= 0) {
            return Vec3.ZERO;
        }
        return turnOffset(p, s.renderFrame(pt, new Quaternionf()), pt);
    }

    /** То же для заданной рамки (у модели она может быть своя). / The same for a given frame (the model may have its own). */
    public static Vec3 turnOffset(Player p, Quaternionf frame, float pt) {
        ClimbState s = ClimbLogic.state(p);
        Vector3f up = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
        return turnOffset(s, new Vec3(up.x, up.y, up.z), pt);
    }
}
