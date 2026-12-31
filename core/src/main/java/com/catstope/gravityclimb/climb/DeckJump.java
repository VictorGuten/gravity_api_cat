package com.catstope.gravityclimb.climb;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.slf4j.Logger;

/**
 * 26.12: прыжок с палубы корабля (Sable) при /climb - весь полёт считаем сами, в координатах корабля.
 * Зачем: пока игрок стоит, его держит повёрнутая коробка, ровная по палубе. На прыжке движение уходило к ванили, а там Sable
 * сталкивает игрока коробкой, ровной по миру. На наклонённой палубе её угол уже был внутри досок (до 0.07 блока), и прыжок
 * то срабатывал, то нет (видео автора). Теперь в воздухе остаётся та же повёрнутая коробка: на взлёте и посадке ничего не
 * меняется, а корабль везёт прыгнувшего вместе с собой, и он приземляется на то же место.
 * Скорость, управление в воздухе, тяжесть и трение - как у ванили, по миру.
 * 26.12 (0.9.18): то же для штук Create. На ровной вращающейся штуке прыжок гасил наш же шаг: игрок ещё считался прилипшим.
 *
 * A jump off the deck of a (Sable) ship with /climb - we compute the whole flight ourselves, in the ship's coordinates.
 * Why: while the player stands, he is held by the turned box, straight relative to the deck. On a jump the movement went to
 * vanilla, and there Sable collides the player by a world-straight box. On a tilted deck its corner was already inside the
 * planks (up to 0.07 of a block), and the jump worked only sometimes (the author's video). Now the same turned box stays in the
 * air: nothing changes on take-off and landing, and the ship carries the jumper along, so he lands at the same place.
 * Speed, air control, gravity and drag are as in vanilla, in the world.
 * The same for Create contraptions. On a level spinning contraption our own step cancelled the jump: the player still counted
 * as attached.
 */
final class DeckJump {
    private DeckJump() {}

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Дольше этого (тиков) прыжок не длится: дальше - обычное падение. / A jump does not last longer (ticks): then it is an ordinary fall. */
    private static final int MAX_TICKS = 60;
    /** Опустился ниже места прыжка на столько блоков - сошёл с корабля. / Sank below the take-off point by this many blocks - left the ship. */
    private static final double MAX_DROP = 1.5;
    /** Быстрее этого (блоков за тик) вращающаяся палуба не отбрасывает. / A spinning deck does not throw faster than this (blocks per tick). */
    private static final double MAX_THROW = 1.0;

    /**
     * Палуба, с которой прыжок считаем сами: корабль Sable или штука Create. Не наклонная лента: она неподвижна
     * (replacesWorldBlocks), там всё по-старому. Лента на корабле (host) движется вместе с ним - она палуба.
     * A deck off which we compute the jump ourselves: a Sable ship or a Create contraption. Not a sloped belt: it does not move
     * (replacesWorldBlocks), everything is as before there. A belt on a ship (host) moves along with it - it is a deck.
     */
    private static boolean isDeck(MovingSurface c) {
        return c.alignsHitbox() && (!c.replacesWorldBlocks() || c.host() != null);
    }

    /**
     * Раз в тик, пока игрок стоит на корабле: на сколько за тик сдвинулась точка под ногами и повернулся корабль. Меряем сами,
     * всегда в одном месте тика: прошлую позу Sable у стоящего корабля может не обновлять.
     * Once per tick while the player stands on a ship: how far the point underfoot moved and the ship turned in a tick. We
     * measure it ourselves, always at the same place of the tick: Sable may not update the last pose of a resting ship.
     */
    static void measure(Player p, ClimbState s) {
        // в прыжке меряем дальше: приземлился и сразу прыгнул снова - вращение уже известно
        // keep measuring during a jump: landed and jumped again at once - the spin is already known
        MovingSurface c = s.attached ? s.carrier : s.deckJump;
        if (c == null || !isDeck(c) || !c.isValid()) {
            s.deckSeen = null;
            return;
        }
        org.joml.Quaternionf now = MovingSurfaces.orientation(c);
        s.deckMove = Vec3.ZERO;
        s.deckSpin = 0.0;
        if (now != null && c.equals(s.deckSeen) && s.deckSeenTick == p.tickCount - 1 && s.deckSeenOrient != null) {
            s.deckMove = c.toWorld(s.deckSeenLocal).subtract(s.deckSeenWorld);
            org.joml.Quaternionf turn = now.mul(new org.joml.Quaternionf(s.deckSeenOrient).conjugate(), new org.joml.Quaternionf());
            s.deckSpin = Math.toDegrees(2.0 * Math.acos(Math.min(1.0, Math.abs(turn.w))));
        }
        s.deckSeen = c;
        s.deckSeenTick = p.tickCount;
        s.deckSeenOrient = now;
        s.deckSeenLocal = c.toLocal(ClimbLogic.anchor(p));
        s.deckSeenWorld = c.toWorld(s.deckSeenLocal);
    }

    /**
     * Начало тика, до проверки прыжка: игра даёт прыгнуть, только если игрок «на земле». Кто держится за палубу, тот на земле,
     * даже если она уходит вниз (лифт на спуске, автор: вверх прыгается, вниз - нет). Плюс запись в лог, пока зажат прыжок.
     * The start of a tick, before the jump check: the game allows a jump only if the player is "on ground". Whoever holds on to
     * a deck is on ground, even if it goes away downwards (a descending elevator, the author: jumping works going up and not
     * going down). Plus a log line while jump is held.
     */
    static void standing(Player p, ClimbState s) {
        boolean wasOnGround = p.onGround();
        if (s.attached && s.enabled && !s.hasCustomGravity() && s.carrier != null && isDeck(s.carrier) && s.carrier.isValid()
                && ClimbLogic.turnsHitbox(s, s.carrier) && ClimbLogic.physicsActive(p, s)) {
            p.setOnGround(true);
        }
        if (s.deckJump == null && MovingSurfaces.any() && DebugLog.on(p.level().isClientSide) && p.tickCount % 20 == 0
                && com.catstope.gravityclimb.client.HandSway.jumpHeld(p)) {
            LOGGER.info("[Climb deck jump] jump held: attached {}, on ground {}, structure {}, cooldown {}, normal y {}, up y {}, deck move y {}, speed y {} | {}",
                    s.attached, wasOnGround, s.carrier != null, s.jumpCooldown, String.format("%.4f", s.surfaceNormal.y),
                    String.format("%.4f", s.upY()), String.format("%.3f", s.deckMove.y),
                    String.format("%.3f", p.getDeltaMovement().y), s.debugInfo);
        }
    }

    /** На сколько блоков ниже ног ищем постройку для расчёта падения. / How many blocks below the feet a structure is looked for in the fall computation. */
    private static final double FALL_REACH = 2.5;

    /**
     * Сервер, /climb: сдвиг игрока по высоте для урона от падения. В прыжке на лифте, который едет вниз, сервер засчитывал в
     * высоту падения и путь самого лифта - и бил игрока при мягком приземлении (автор, 0.9.20). Если под ногами есть постройка,
     * считаем спуск относительно неё. Урон от этого может стать только меньше; настоящее падение на постройку считается.
     * Server, /climb: the player's vertical shift for fall damage. In a jump on a descending elevator the server also counted the
     * elevator's own path as falling and hurt the player on a soft landing (the author, 0.9.20). If there is a structure under the
     * feet, the descent is computed relative to it. Damage can only become smaller; a real fall onto a structure still counts.
     */
    static double serverFall(Player p, ClimbState s, double dy) {
        if (!s.enabled || p.level().isClientSide || !MovingSurfaces.any()) {
            s.fallDeck = null;
            return dy;
        }
        AABB body = p.getBoundingBox();
        AABB area = new AABB(body.minX, body.minY - FALL_REACH, body.minZ, body.maxX, body.minY + 0.5, body.maxZ);
        MovingSurface before = s.fallDeck;
        MovingSurface[] under = new MovingSurface[1];
        MovingSurfaces.collectBoxes(p, area, (c, box) -> {
            if (isDeck(c) && (under[0] == null || c.equals(before))) {
                under[0] = c; // прежняя постройка важнее / the previous structure goes first
            }
        });
        MovingSurface c = under[0];
        Vec3 last = s.fallDeckLocal;
        s.fallDeck = c;
        s.fallDeckLocal = c == null ? null : c.toLocal(p.position());
        if (c == null || last == null || !c.equals(before) || dy >= 0.0) {
            return dy;
        }
        double own = p.getY() - c.toWorld(last).y; // от точки постройки, где игрок был в прошлый раз / from the structure's point where he was last time
        return Double.isFinite(own) ? Math.min(0.0, Math.max(dy, own)) : dy;
    }

    /**
     * Начать прыжок с палубы. false - это не наш случай (не корабль, своя гравитация, чужой игрок).
     * Start a jump off the deck. false - not our case (not a ship, own gravity, another player).
     */
    static boolean start(Player p, ClimbState s) {
        MovingSurface c = s.carrier;
        if (c == null || !s.enabled || !isDeck(c) || !ClimbLogic.turnsHitbox(s, c) || s.hasCustomGravity()
                || !p.level().isClientSide || !p.isLocalPlayer()) {
            return false;
        }
        Direction axis = s.alignedAxis;
        if (axis == null || !c.equals(s.alignedFor)) {
            Vec3 up = c.dirToLocal(s.surfaceNormal);
            axis = Direction.getNearest(up.x, up.y, up.z);
        }
        s.deckJump = c;
        s.deckJumpAxis = axis;
        s.deckJumpAt = c.toLocal(ClimbLogic.anchor(p));
        s.deckJumpFrom = s.deckJumpAt;
        s.deckJumpTicks = 0;
        s.deckJumpTop = 0.0;
        // быстро вращается - в воздухе не везём, а отбрасываем, как с карусели (автор: «меня должно откинуть»)
        // spins fast - in the air we do not carry him but throw him off, as from a merry-go-round (the author's wish)
        boolean known = c.equals(s.deckSeen) && p.tickCount - s.deckSeenTick <= 1;
        s.deckJumpFree = known && s.deckSpin > com.catstope.gravityclimb.Settings.deckSpinLimit();
        s.deckThrow = Vec3.ZERO;
        s.deckJumpUp = deckUp(s);
        if (s.deckJumpFree) {
            Vec3 fling = s.deckMove.scale(com.catstope.gravityclimb.Settings.spinThrow());
            double speed = fling.length();
            s.deckThrow = speed > MAX_THROW ? fling.scale(MAX_THROW / speed) : fling;
        }
        note(p, "start: deck move y {}, spin {}, free {}", String.format("%.3f", s.deckMove.y),
                String.format("%.1f", s.deckSpin), s.deckJumpFree);
        c.releasePlayer(p); // везём сами: вдвоём с Sable вышло бы дважды / we carry him: together with Sable it would be twice
        return true;
    }

    /**
     * Корабль сдвинулся - сдвинуть и летящего игрока (вызывается там же, где перенос стоящего: carryWithSurface).
     * The ship has moved - move the flying player too (called at the same places as the carry of a standing one:
     * carryWithSurface).
     */
    static void carry(Player p, ClimbState s) {
        if (s.deckJump == null) {
            return;
        }
        if (s.attached || !s.enabled || s.hasCustomGravity() || !s.deckJump.isValid() || !ClimbLogic.physicsActive(p, s)) {
            note(p, "stopped after {} ticks: attached again {}, height {}, deck move y {}", s.deckJumpTicks,
                    s.attached, String.format("%.2f", s.deckJumpTop), String.format("%.3f", s.deckMove.y));
            s.deckJump = null;
            return;
        }
        if (s.deckJumpFree) {
            return; // отбросило: летим сами по себе / thrown off: we fly on our own
        }
        Vec3 move = s.deckJump.toWorld(s.deckJumpAt).subtract(ClimbLogic.anchor(p));
        if (!Double.isFinite(move.x) || !Double.isFinite(move.y) || !Double.isFinite(move.z) || move.lengthSqr() > 16.0 * 16.0) {
            s.deckJump = null; // телепорт или сбой позы / a teleport or a broken pose
            return;
        }
        if (move.lengthSqr() > 1.0E-12) {
            p.setPos(p.position().add(move));
        }
    }

    /**
     * Один тик полёта вместо ванильного travel(). false - полёт не наш или закончился: работает ваниль.
     * One tick of the flight instead of vanilla travel(). false - the flight is not ours or is over: vanilla works.
     */
    static boolean travel(Player p, ClimbState s, Vec3 input) {
        if (s.deckJump == null) {
            return false;
        }
        carry(p, s);
        MovingSurface c = s.deckJump;
        if (c == null) {
            return false;
        }
        if (p.isInWater() || p.isInLava() || p.onClimbable() || p.hasEffect(MobEffects.LEVITATION)) {
            return handOver(p, s, "water, ladder or levitation");
        }
        Direction axis = s.deckJumpAxis;
        Vec3 up = ClimbLogic.axisVec(axis);

        // управление в воздухе - как Player.getFlyingSpeed / air control - as Player.getFlyingSpeed
        Vec3 v = p.getDeltaMovement();
        double lenSq = input.lengthSqr();
        if (lenSq > 1.0E-7) {
            Vec3 in = (lenSq > 1.0 ? input.normalize() : input).scale(p.isSprinting() ? 0.025999999 : 0.02);
            Vector3f w = ClimbLogic.localInput(in.x, in.z, p.getYRot());
            s.moveFrame().transform(w);
            v = v.add(w.x, 0.0, w.z);
        }

        // шаг: блоки корабля - в его координатах, блоки мира и другие постройки - той же повёрнутой коробкой
        // the step: the ship's blocks - in its coordinates, world blocks and other structures - by the same turned box
        Vec3 vL = c.dirToLocal(v);
        AABB box = ClimbLogic.alignedLocalBox(p, c, axis);
        List<AABB> shapes = new ArrayList<>();
        c.collectLocalBoxes(box.expandTowards(vL).inflate(0.02), shapes::add);
        Vec3 dL = ClimbLogic.clipLocal(box, shapes, up, vL);
        if (dL.lengthSqr() > 1.0E-14 && ClimbLogic.alignedBoxHitsWorld(p, c, axis, dL)) {
            dL = ClimbLogic.slideAlongWorld(p, c, axis, dL, shapes);
        }
        if (dL.lengthSqr() > 1.0E-14) {
            p.setPos(p.position().add(c.dirToWorld(dL)));
        }
        s.ownStep = c.dirToWorld(dL);
        s.ownStepTick = p.tickCount;
        s.deckJumpAt = c.toLocal(ClimbLogic.anchor(p));
        s.deckJumpTicks++;
        double height = s.deckJumpAt.subtract(s.deckJumpFrom).dot(up);
        s.deckJumpTop = Math.max(s.deckJumpTop, height);

        // упёрся - скорость по этой оси корабля гаснет / ran into something - the speed along this ship axis is cancelled
        boolean landed = vL.dot(up) < 0.0 && dL.dot(up) > vL.dot(up) + 1.0E-6;
        Vec3 left = c.dirToWorld(new Vec3(Math.abs(dL.x - vL.x) > 1.0E-6 ? 0.0 : vL.x,
                Math.abs(dL.y - vL.y) > 1.0E-6 ? 0.0 : vL.y, Math.abs(dL.z - vL.z) > 1.0E-6 ? 0.0 : vL.z));
        p.resetFallDistance();
        if (landed) {
            p.setDeltaMovement(left.x * 0.91, left.y, left.z * 0.91);
            p.setOnGround(true);
            ClimbLogic.animateLegs(p, s, false);
            s.deckJump = null;
            s.jumpCooldown = 0; // стоим - можно сразу держаться / we stand - may hold at once
            note(p, "landed after {} ticks, height {}, ship spin {} deg/tick, thrown {}", s.deckJumpTicks,
                    String.format("%.2f", s.deckJumpTop), String.format("%.1f", s.deckSpin), String.format("%.2f", s.deckThrow.length()));
            return true;
        }
        double gravity = p.getGravity();
        if (left.y <= 0.0 && p.hasEffect(MobEffects.SLOW_FALLING)) {
            gravity = Math.min(gravity, 0.01);
        }
        p.setDeltaMovement(left.x * 0.91, (left.y - gravity) * 0.98, left.z * 0.91);
        p.setOnGround(false);
        ClimbLogic.animateLegs(p, s, false);
        if (s.deckJumpTicks > MAX_TICKS || height < -MAX_DROP) {
            handOver(p, s, "left the ship");
        }
        return true;
    }

    /**
     * Летит ли игрок сейчас в прыжке с палубы (для плавной отрисовки по позе корабля), и над каким кораблём.
     * Whether the player is now in a jump off a deck (for smooth drawing by the ship's pose), and above which ship.
     */
    static MovingSurface flyingOver(Player p, ClimbState s) {
        return p.isLocalPlayer() && !s.attached && s.deckJump != null && !s.deckJumpFree && s.deckJump.isValid()
                ? s.deckJump : null;
    }

    /**
     * Идёт ли прыжок с палубы. / Whether a jump off a deck is going on.
     */
    static boolean flying(ClimbState s) {
        return !s.attached && s.deckJump != null && s.deckJump.isValid();
    }

    /**
     * «Верх» палубы, с которой прыгнули, в мире - сейчас, а не в момент прыжка: корабль мог наклониться.
     * The "up" of the deck jumped from, in the world - now and not at the moment of the jump: the ship may have tilted.
     * С быстро вращающейся - каким был в момент прыжка. / Off a fast spinning one - as it was at the moment of the jump.
     */
    static Vec3 up(ClimbState s) {
        return s.deckJumpFree ? s.deckJumpUp : deckUp(s);
    }

    private static Vec3 deckUp(ClimbState s) {
        Vec3 up = s.deckJump.dirToWorld(ClimbLogic.axisVec(s.deckJumpAxis));
        return up.lengthSqr() > 1.0E-8 ? up.normalize() : ClimbState.WORLD_UP;
    }

    /**
     * Дальше - обычное падение. Привязку к Sable не возвращаем: с ней Sable считал, что игрок всё ещё на палубе, и камера
     * уходила к земле (автор, 0.9.15).
     * From here on - an ordinary fall. The binding to Sable is not returned: with it Sable thought the player was still on the
     * deck, and the camera went down to the ground (the author, 0.9.15).
     */
    private static boolean handOver(Player p, ClimbState s, String why) {
        s.deckJump = null;
        note(p, "over after {} ticks: {}, height {}", s.deckJumpTicks, why, String.format("%.2f", s.deckJumpTop));
        return false;
    }

    /** Строка о прыжке, только с подробным логом. / A line about a jump, only with the detailed log on. */
    private static void note(Player p, String text, Object... values) {
        if (DebugLog.on(p.level().isClientSide)) {
            LOGGER.info("[Climb deck jump] " + text, values);
        }
    }
}
