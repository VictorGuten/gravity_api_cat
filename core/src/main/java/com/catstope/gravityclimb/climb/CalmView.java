package com.catstope.gravityclimb.climb;

import net.minecraft.world.phys.Vec3;

/**
 * Спокойная камера на мелком рельефе (22.12): лестница для маленькой модели, решётки, капельник.
 *
 * Для маленького игрока каждая ступенька - отдельные «пол» и «стена», и камера каждые полблока поворачивалась на 90°.
 * Здесь считается, сколько игрок прошёл между поворотами поверхности. Если повороты идут один за другим, камера и модель
 * смотрят по СРЕДНЕМУ направлению поверхности за последний путь - лестница ощущается пандусом. Один отдельный поворот
 * (угол, залез на стену) - как раньше.
 *
 * Усредняется только «куда повернуть рамку». Поверхность, хитбокс, прилипание и ходьба - по настоящим граням
 * (усреднять саму поверхность нельзя: на стыках блоков она начинает дрожать).
 *
 * Calm camera on small relief: stairs for a small model, bars, dripstone.
 *
 * For a small player every step is a separate "floor" and "wall", and the camera turned by 90 degrees every half a block.
 * Here we count how far the player has walked between surface turns. If the turns follow one another, the camera and the
 * model look along the AVERAGE direction of the surface over the last stretch - stairs feel like a ramp. A single separate
 * turn (a corner, climbing onto a wall) works as before.
 *
 * Only "where to turn the frame" is averaged. The surface, the hitbox, sticking and walking use the real faces (the surface
 * itself must not be averaged: it starts trembling at block joints).
 */
public final class CalmView {
    /**
     * Повороты ближе друг к другу, чем столько блоков пути, - мелкий рельеф. Ступенька - 0.5 блока.
     * Turns closer to each other than this many blocks of the path are small relief. A stair step is 0.5 of a block.
     */
    static final double NEAR = 0.75;
    /**
     * За какой путь (блоков) усредняется направление.
     * Over what path (in blocks) the direction is averaged.
     */
    static final double WINDOW = 1.5;
    /**
     * Дальше стольких градусов от настоящей поверхности камера не отстаёт.
     * The camera never lags behind the real surface by more than this many degrees.
     */
    static final double MAX_LAG_DEG = 65.0;
    /**
     * Сколько тиков стоять на месте, чтобы камера встала ровно по поверхности.
     * How many ticks to stand still for the camera to align exactly with the surface.
     */
    static final int REST_TICKS = 15;

    private Vec3 average;
    private Vec3 lastFace;
    private Vec3 lastPos;
    private double sinceTurn;
    private int turns;
    private int rest;
    private boolean calm;

    /**
     * Включено ли сейчас сглаживание.
     * Whether smoothing is on now.
     */
    public boolean isCalm() {
        return calm;
    }

    /**
     * Забыть всё: отцепился, движущаяся постройка, телепорт.
     * Forget everything: detached, a moving structure, a teleport.
     */
    public void reset() {
        average = null;
        lastFace = null;
        lastPos = null;
        sinceTurn = 0.0;
        turns = 0;
        rest = 0;
        calm = false;
    }

    /**
     * Раз в тик. normal - настоящая поверхность, pos - центр кубика у ног (не прыгает при повороте хитбокса).
     * Возвращает, куда поворачивать рамку: normal или среднее направление.
     * Once per tick. normal - the real surface, pos - the centre of the foot cube (does not jump when the hitbox turns).
     * Returns where to turn the frame: normal or the average direction.
     */
    public Vec3 update(Vec3 normal, Vec3 pos) {
        double moved = lastPos == null ? 0.0 : pos.distanceTo(lastPos);
        if (lastPos == null || moved > 2.0) {
            reset();
            average = normal;
            lastFace = normal;
            lastPos = pos;
            return normal;
        }
        lastPos = pos;
        sinceTurn += moved;
        rest = moved < 1.0E-3 ? rest + 1 : 0;
        average = average.lerp(normal, 1.0 - Math.exp(-moved / WINDOW));

        if (normal.dot(lastFace) < 0.5) { // поверхность повернулась больше чем на 60° / the surface turned by more than 60 degrees
            turns = sinceTurn <= NEAR ? turns + 1 : 1;
            sinceTurn = 0.0;
            lastFace = normal;
            calm |= turns >= 2;
        }
        if (sinceTurn > NEAR || rest >= REST_TICKS) {
            calm = false;
            turns = Math.min(turns, 1);
        }
        if (!calm || average.lengthSqr() < 0.05) {
            if (!calm) {
                // пока рельеф обычный, среднее идёт следом за поверхностью - сглаживание начнётся без рывка
                // while the relief is ordinary, the average follows the surface - smoothing will start without a jerk
                average = average.lerp(normal, 0.1);
            }
            return normal;
        }
        return within(normal, average.normalize(), MAX_LAG_DEG);
    }

    /**
     * Направление want, но не дальше maxDeg градусов от normal.
     * The direction want, but no farther than maxDeg degrees from normal.
     */
    private static Vec3 within(Vec3 normal, Vec3 want, double maxDeg) {
        double limit = Math.toRadians(maxDeg);
        double angle = Math.acos(Math.max(-1.0, Math.min(1.0, normal.dot(want))));
        if (angle <= limit) {
            return want;
        }
        Vec3 side = want.subtract(normal.scale(normal.dot(want)));
        if (side.lengthSqr() < 1.0E-8) {
            return normal;
        }
        return normal.scale(Math.cos(limit)).add(side.normalize().scale(Math.sin(limit)));
    }

    /**
     * Повернуть единичный вектор from к to на тот же угол за тик, что и рамку без сглаживания
     * (ClimbLogic.rotateFrameToward) - «верх» для правил поиска поверхности.
     * Turn the unit vector from towards to by the same angle per tick as the frame without smoothing
     * (ClimbLogic.rotateFrameToward) - the "up" for the surface search rules.
     */
    static Vec3 turn(Vec3 from, Vec3 to) {
        double angle = Math.acos(Math.max(-1.0, Math.min(1.0, from.dot(to))));
        if (angle < 1.0E-4) {
            return to;
        }
        double step = Math.toDegrees(angle) * com.catstope.gravityclimb.Settings.cameraTurnSpeed();
        step = Math.min(com.catstope.gravityclimb.Settings.cameraTurnMax(), Math.max(step, com.catstope.gravityclimb.Settings.cameraTurnMin()));
        return within(to, from, Math.max(0.0, Math.toDegrees(angle) - step));
    }
}
