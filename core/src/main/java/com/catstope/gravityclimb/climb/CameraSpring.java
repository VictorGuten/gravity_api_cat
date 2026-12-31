package com.catstope.gravityclimb.climb;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 31.12: камера «на пружине» (защита от укачивания). Модель встаёт на новую поверхность сразу, а камера догоняет её: мягко
 * трогается, мягко останавливается и работает всегда одинаково. Если поверхность меняется туда-сюда быстрее, чем камера успевает,
 * получается среднее направление. Только математика, без классов игры.
 * The camera "on a spring" (motion sickness protection). The model stands on the new surface at once, and the camera catches up:
 * starts softly, stops softly and always works the same way. If the surface changes back and forth faster than the camera can
 * follow, the average direction comes out. Only math, no game classes.
 */
public final class CameraSpring {
    private static final float DEG = (float) (Math.PI / 180.0);
    /**
     * Порог отставания камеры от модели (просьба автора: идёшь вокруг столбика - камера не поспевала). Ненадолго можно отстать
     * на WIDE градусов: в пещере поворот идёт туда-сюда, и тесный порог дёргал бы камеру на каждом выступе. Если же камера отстаёт
     * в одну и ту же сторону от TIGHTEN_FROM до TIGHTEN_TO тиков, порог сжимается до заданного в настройках.
     * The limit of the camera's lag behind the model (the author's wish: walking around a post, the camera could not keep up). For a
     * short time it may lag by WIDE degrees: in a cave the turns go back and forth, and a tight limit would jerk the camera at every
     * ledge. If the camera lags to the same side for TIGHTEN_FROM to TIGHTEN_TO ticks, the limit tightens to the one in the settings.
     */
    static final float WIDE = 80.0F, TIGHTEN_FROM = 10.0F, TIGHTEN_TO = 20.0F;
    /** За сколько градусов до порога камера начинает мягко догонять. / How many degrees before the limit the camera starts to catch up softly. */
    private static final float SOFT = 12.0F * DEG;
    /** Отставание, с которого считаем тики. / The lag from which ticks are counted. */
    private static final float COUNT_FROM = 25.0F * DEG;
    private static final float DONE = 0.2F * DEG;
    /** Переворот с потолка: пока камера не ближе этого, ей можно отстать сильнее. / A flip off a ceiling: until the camera is closer than this, it may lag more. */
    private static final float FLIP_DONE = 45.0F * DEG;
    private static final float FLIP_WIDE = 150.0F;

    /** Скорость поворота (ось * радианы за тик). / Turn speed (axis * radians per tick). */
    private final Vector3f speed = new Vector3f();
    private boolean flip;
    /** В какую сторону и сколько тиков камера отстаёт. / To which side and for how many ticks the camera lags. */
    private final Vector3f lagAxis = new Vector3f();
    private int lagTicks;

    public void reset() {
        speed.zero();
        flip = false;
        lagTicks = 0;
    }

    /**
     * Один тик: повернуть рамку камеры frame ближе к рамке модели body - целиком, вместе с направлением «вперёд», а не только
     * «верхом»: если догонять один «верх», камера и модель, обойдя угол разными путями, смотрели бы в разные стороны (автор: «бегу
     * вперёд, а меня оттягивает назад»). flipping - модель переворачивается почти на 180; ticks - плавность; limit - порог
     * отставания в градусах. Возвращает true, когда догнала точно.
     * One tick: turn the camera frame closer to the model's frame body - as a whole, together with the "forward" direction, not only
     * with "up": if only "up" were followed, the camera and the model, having rounded a corner by different paths, would look different
     * ways (the author: "I run forward and am pulled back"). flipping - the model is turning over by almost 180; ticks - smoothness;
     * limit - the lag limit in degrees. Returns true when it has caught up exactly.
     */
    public boolean step(Quaternionf frame, Quaternionf body, boolean flipping, float ticks, float limit) {
        Vector3f left = left(frame, body);
        flip = flipping || (flip && left.length() > FLIP_DONE);
        // пружина без раскачки: проскочить цель и вернуться она не может
        // a spring without swinging: it cannot overshoot the target and come back
        float w = 2.0F / Math.max(ticks, 2.0F);
        float fade = 1.0F / (1.0F + w + 0.48F * w * w + 0.235F * w * w * w);
        Vector3f pull = new Vector3f(speed).sub(new Vector3f(left).mul(w));
        Vector3f turn = new Vector3f(pull).sub(left).mul(fade).add(left);
        speed.sub(pull.mul(w)).mul(fade);
        float step = turn.length();
        if (step > 1.0E-6F) {
            frame.premul(new Quaternionf().rotationAxis(step, turn.div(step))).normalize();
        }
        keepUp(frame, body, limit);
        if (left(frame, body).length() < DONE && speed.length() < DONE) {
            speed.zero();
            frame.set(body);
            return true;
        }
        return false;
    }

    /** Сколько камере осталось до модели: ось * угол, кратчайшим путём. / How far the camera is from the model: axis * angle, the shortest way. */
    private static Vector3f left(Quaternionf frame, Quaternionf body) {
        Quaternionf d = body.mul(frame.conjugate(new Quaternionf()), new Quaternionf()).normalize();
        float sign = d.w < 0.0F ? -1.0F : 1.0F;
        Vector3f v = new Vector3f(d.x, d.y, d.z).mul(sign);
        float sin = v.length();
        return sin < 1.0E-7F ? v.zero() : v.mul(2.0F * (float) Math.atan2(sin, d.w * sign) / sin);
    }

    /**
     * Не дать камере отстать от модели дальше порога: подтянуть её к body и передать часть этого хода пружине, чтобы не было удара.
     * Do not let the camera lag behind the model beyond the limit: pull it towards body and pass a part of this movement to the spring,
     * so that there is no jerk.
     */
    private void keepUp(Quaternionf frame, Quaternionf body, float limit) {
        Vector3f axis = left(frame, body);
        float lag = axis.length();
        if (lag < 1.0E-5F) {
            lagTicks = 0;
            return;
        }
        axis.normalize();
        boolean same = axis.dot(lagAxis) > 0.5F;
        lagTicks = !same || flip ? 0 : lag > COUNT_FROM ? lagTicks + 1 : Math.max(lagTicks - 3, 0);
        lagAxis.set(axis);
        float part = Math.max(0.0F, Math.min(1.0F, (lagTicks - TIGHTEN_FROM) / (TIGHTEN_TO - TIGHTEN_FROM)));
        float free = (Math.max(flip ? FLIP_WIDE : WIDE, limit) * (1.0F - part) + limit * part) * DEG - SOFT;
        if (lag <= free) {
            return;
        }
        float pull = lag - free - SOFT * (1.0F - (float) Math.exp(-(lag - free) / SOFT));
        frame.premul(new Quaternionf().rotationAxis(pull, axis)).normalize();
        speed.add(axis.mul(pull * 0.5F));
    }
}
