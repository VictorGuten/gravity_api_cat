package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.GravityClimb;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Своя гравитация игрока: направление (6 осей) и сила.
 *
 * Простыми словами: у игрока есть «куда тянет» (по умолчанию вниз). Если это не вниз, мод включает тот же
 * механизм, что и для лазания: рамка поворачивается так, что «пол» игрока - грань навстречу гравитации,
 * хитбокс поворачивается, камера наклоняется. Без /climb игрок держится только за этот «пол»; в воздухе
 * он падает в сторону гравитации (это делает airTravel вместо ванили). С /climb он лазает как обычно,
 * а отпустив стену, падает к своему «полу».
 *
 * Сила гравитации - множитель ванильного атрибута minecraft:gravity (модификатор с id
 * gravity_climb_api:strength). Ваниль сама сохраняет его в файле игрока и передаёт клиенту, а при обычной
 * гравитации вниз сама же и применяет: прыжки выше, падение медленнее (Луна) или наоборот (Юпитер).
 *
 * Менять гравитацию нужно на сервере (команда, GravityClimbAPI): сервер шлёт её клиентам (ClimbNetwork).
 *
 * The player's own gravity: direction (6 axes) and strength.
 *
 * In plain words: the player has a "where it pulls" (down by default). If it is not down, the mod turns on the same
 * mechanism as for climbing: the frame turns so that the player's "floor" is the face opposite to gravity, the hitbox turns,
 * the camera tilts. Without /climb the player holds only on to this "floor"; in the air he falls in the direction of gravity
 * (airTravel does it instead of vanilla). With /climb he climbs as usual, and having let go of a wall falls to his "floor".
 *
 * The strength of gravity is a multiplier of the vanilla attribute minecraft:gravity (a modifier with the id
 * gravity_climb_api:strength). Vanilla itself saves it in the player file and sends it to the client, and with normal
 * gravity down it also applies it: higher jumps and a slower fall (the Moon) or the reverse (Jupiter).
 *
 * Gravity must be changed on the server (command, GravityClimbAPI): the server sends it to the clients (ClimbNetwork).
 */
public final class GravityLogic {
    private GravityLogic() {}

    /**
     * Id модификатора силы гравитации на атрибуте minecraft:gravity.
     * Id of the gravity strength modifier on the minecraft:gravity attribute.
     */
    public static final ResourceLocation STRENGTH_MODIFIER =
            ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "strength");
    /**
     * Пределы силы: 0 - невесомость, 10 - в десять раз тяжелее обычного.
     * Limits of the strength: 0 - weightlessness, 10 - ten times heavier than normal.
     */
    public static final double MIN_STRENGTH = 0.0;
    public static final double MAX_STRENGTH = 10.0;

    /**
     * Задать направление гравитации (куда тянет). Обе стороны; рассылку делает вызывающий (GravityClimbAPI).
     * Игрок отцепляется от поверхности: дальше поиск поверхности сам решит, за что держаться при новой гравитации,
     * а рамка плавно повернётся к новому «верху» (без рывка камеры).
     * Set the direction of gravity (where it pulls). Both sides; the caller sends it out (GravityClimbAPI). The player
     * detaches from the surface: then the surface search itself decides what to hold on to with the new gravity, and the
     * frame turns smoothly to the new "up" (without a camera jerk).
     */
    public static void setGravity(Player p, Direction gravity) {
        ClimbState s = ClimbLogic.state(p);
        if (gravity == null || s.gravity == gravity) {
            return;
        }
        s.gravity = gravity;
        s.keepUp = null;
        s.attached = false;
        s.lockedTarget = null;
        s.lockTicks = 0;
        s.jumpCooldown = 0;
        s.carrier = null;
        p.resetFallDistance();
    }

    /**
     * Задать силу гравитации (1 - обычная). Пишется в модификатор атрибута minecraft:gravity: при силе 1
     * модификатор убирается совсем. Вызывать на сервере - атрибут ваниль сама отправит клиенту.
     * Set the strength of gravity (1 - normal). Written to a modifier of the minecraft:gravity attribute: with strength 1
     * the modifier is removed completely. Call on the server - vanilla sends the attribute to the client by itself.
     */
    public static void setStrength(Player p, double strength) {
        if (!Double.isFinite(strength)) {
            return;
        }
        double value = clampStrength(strength);
        ClimbState s = ClimbLogic.state(p);
        s.gravityStrength = value;
        if (s.zone == null) { // в зоне действует её сила, своя вернётся на выходе / in a zone its strength works, the own one will return on leaving
            applyStrength(p, value, true);
        }
    }

    private static double clampStrength(double strength) {
        return Math.max(MIN_STRENGTH, Math.min(MAX_STRENGTH, strength));
    }

    /**
     * Поставить силу в атрибут. saved = false - на время (зона): в файл игрока не попадёт.
     * Put the strength into the attribute. saved = false - temporarily (a zone): it will not get into the player file.
     */
    private static void applyStrength(Player p, double value, boolean saved) {
        AttributeInstance gravity = p.getAttribute(Attributes.GRAVITY);
        if (gravity == null) {
            return;
        }
        gravity.removeModifier(STRENGTH_MODIFIER);
        if (Math.abs(value - 1.0) > 1.0E-6) {
            // ADD_MULTIPLIED_TOTAL: итог * (1 + amount), то есть итог * value
            // ADD_MULTIPLIED_TOTAL: total * (1 + amount), that is total * value
            AttributeModifier mod = new AttributeModifier(STRENGTH_MODIFIER, value - 1.0,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
            if (saved) {
                gravity.addPermanentModifier(mod);
            } else {
                gravity.addTransientModifier(mod);
            }
        }
    }

    // ------------------------------------------------------------------------------------------
    // зоны гравитации (23.12): пока игрок внутри, действует гравитация зоны, а своя запомнена и вернётся на выходе
    // gravity zones: while the player is inside, the zone's gravity works, and his own is remembered and returns on leaving

    /**
     * Своя гравитация игрока - та, что без зоны.
     * The player's own gravity - the one without a zone.
     */
    public static Direction ownGravity(Player p) {
        ClimbState s = ClimbLogic.state(p);
        return s.zone != null ? s.ownGravity : s.gravity;
    }

    /**
     * Своя сила гравитации - та, что без зоны.
     * The own strength of gravity - the one without a zone.
     */
    public static double ownStrength(Player p) {
        ClimbState s = ClimbLogic.state(p);
        return s.zone != null ? s.gravityStrength : getStrength(p);
    }

    /**
     * Сервер: сменить СВОЮ гравитацию. Возвращает true, если изменилась (надо разослать).
     * Server: change the player's OWN gravity. Returns true if it changed (must be sent out).
     */
    public static boolean setOwnGravity(Player p, Direction gravity) {
        ClimbState s = ClimbLogic.state(p);
        if (s.zone != null) {
            boolean other = s.ownGravity != gravity;
            s.ownGravity = gravity;
            return other; // клиенту нужна для выхода из зоны / the client needs it for leaving the zone
        }
        boolean changed = s.gravity != gravity;
        setGravity(p, gravity);
        return changed;
    }

    /**
     * Сервер и свой игрок на клиенте, каждый тик: действует зона zone (null - никакая). Возвращает true, если направление сменилось.
     * Server and the local player on the client, every tick: the zone zone is in effect (null - none). Returns true if the
     * direction changed.
     */
    public static boolean applyZone(Player p, com.catstope.gravityclimb.zone.GravityZone zone) {
        ClimbState s = ClimbLogic.state(p);
        if (s.leftZoneTicks > 0) {
            s.leftZoneTicks--;
        }
        if (zone == null && s.zone == null) {
            return false;
        }
        if (s.zone == null) { // вошёл: запомнить своё / entered: remember the own one
            s.gravityStrength = getStrength(p);
            s.ownGravity = s.gravity;
            s.zoneStrength = Double.NaN;
        }
        Direction direction = zone != null ? zone.direction() : s.ownGravity;
        if (zone == null) { // вышел: вернуть своё / left: return the own one
            applyStrength(p, s.gravityStrength, true);
        } else if (s.zoneStrength != zone.strength()) {
            s.zoneStrength = zone.strength();
            applyStrength(p, clampStrength(zone.strength()), false);
        }
        String now = zone == null ? null : zone.name();
        if (s.zone != null && !s.zone.equals(now)) {
            s.leftZone = s.zone;
            s.leftZoneTicks = com.catstope.gravityclimb.zone.GravityZones.BACK_TICKS;
        }
        s.zone = now;
        boolean changed = s.gravity != direction;
        setGravity(p, direction);
        return changed;
    }

    /**
     * Сила гравитации игрока - прямо из модификатора атрибута minecraft:gravity (его сохраняет и передаёт клиенту
     * сама игра, поэтому он всегда верный, даже если наш файл состояния не писался).
     * The player's gravity strength - straight from the modifier of the minecraft:gravity attribute (the game itself saves
     * it and sends it to the client, so it is always right even if our state was not written).
     */
    public static double getStrength(Player p) {
        AttributeInstance gravity = p.getAttribute(Attributes.GRAVITY);
        AttributeModifier mod = gravity == null ? null : gravity.getModifier(STRENGTH_MODIFIER);
        return mod == null ? 1.0 : 1.0 + mod.amount();
    }

    /**
     * Перенести гравитацию со старого игрока на нового (возрождение, выход из Энда).
     * Copy gravity from the old player to the new one (respawn, leaving the End).
     */
    public static void copy(Player from, Player to) {
        setGravity(to, ownGravity(from));
        setStrength(to, ownStrength(from));
        ClimbLogic.state(to).showZones = ClimbLogic.state(from).showZones;
    }

    /**
     * Направление «относительно игрока» для команды: left / right / forward / back - туда, куда смотрит игрок
     * в своей рамке (вдоль своего пола), flip - противоположно текущей гравитации.
     * Возвращает ближайшую ось мира или null для неизвестного слова.
     * A direction "relative to the player" for the command: left / right / forward / back - where the player looks in his
     * frame (along his floor), flip - opposite to the current gravity. Returns the nearest world axis or null for an unknown
     * word.
     */
    public static Direction relative(Player p, String word) {
        ClimbState s = ClimbLogic.state(p);
        Vector3f v;
        switch (word) {
            case "left" -> v = ClimbLogic.localInput(1.0, 0.0, p.getYRot()); // ваниль: +x ввода - влево / vanilla: +x of the input is left
            case "right" -> v = ClimbLogic.localInput(-1.0, 0.0, p.getYRot());
            case "forward" -> v = ClimbLogic.localInput(0.0, 1.0, p.getYRot());
            case "back" -> v = ClimbLogic.localInput(0.0, -1.0, p.getYRot());
            case "flip" -> {
                return s.gravity.getOpposite();
            }
            default -> {
                return null;
            }
        }
        s.frame.transform(v);
        return Direction.getNearest(v.x, v.y, v.z);
    }

    /**
     * Повернуть хитбокс к оси axis вокруг его ЦЕНТРА (а не кубика у ног, как при лазании). Нужно, когда гравитацию
     * сменили, а игрок стоит у поверхности: например, гравитация вверх у пола - поворот вокруг ног увёл бы хитбокс
     * в пол, он не повернулся бы, и игрок долетел бы до потолка головой вперёд, так и не встав на него ногами.
     * Только для отцепившегося игрока со своей гравитацией. Возвращает false, если и так не помещается.
     * Turn the hitbox to axis around its CENTRE (not around the foot cube as in climbing). Needed when gravity was changed
     * while the player stands at a surface: for example, gravity up at the floor - a turn around the feet would take the
     * hitbox into the floor, it would not turn, and the player would reach the ceiling head first and never stand on it with
     * his feet. Only for a detached player with his own gravity. Returns false if it does not fit this way either.
     */
    static boolean switchAxisAroundCentre(Player p, ClimbState s, Direction axis) {
        if (s.boxAxis == axis) {
            return true;
        }
        double w = p.getBbWidth(), h = p.getBbHeight();
        Vec3 centre = p.getBoundingBox().getCenter();
        Vec3 feet = centre.subtract(new Vec3(axis.getStepX(), axis.getStepY(), axis.getStepZ()).scale(h * 0.5));
        net.minecraft.world.phys.AABB box = ClimbLogic.orientedBox(feet, axis, w, h).deflate(1.0E-7);
        if (!p.level().noCollision(p, box)
                || MovingSurfaces.intersectsAny(p, box.deflate(w * com.catstope.gravityclimb.Settings.detachBoxTolerance()))) {
            return false;
        }
        Vec3 d = feet.subtract(p.position());
        s.boxAxis = axis;
        p.setPos(feet);
        // плавная интерполяция: прошлые позиции сдвигаются так же
        // smooth interpolation: previous positions are shifted the same way
        p.xo += d.x;
        p.yo += d.y;
        p.zo += d.z;
        p.xOld += d.x;
        p.yOld += d.y;
        p.zOld += d.z;
        return true;
    }


    // ------------------------------------------------------------------------------------------
    // движение при своей гравитации (только свой игрок на клиенте). Всё повторяет ванильные формулы
    // LivingEntity.travel / Player.travel, но «вертикаль» в них - ось гравитации игрока, а не Y мира.
    // movement with own gravity (only the local player on the client). Everything repeats the vanilla formulas of
    // LivingEntity.travel / Player.travel, but the "vertical" in them is the player's gravity axis, not the world's Y.

    /**
     * Своя гравитация в полёте креатива, на элитрах и в воде/лаве - вместо Player.travel целиком
     * (ваниль после travel ещё раз правит вертикальную скорость по Y мира, поэтому перехват здесь, а не в LivingEntity).
     * Возвращает false - пусть дальше работает обычная цепочка (воздух - airTravel, поверхность - ClimbLogic.tryTravel).
     * Own gravity in creative flight, with elytra and in water/lava - instead of the whole Player.travel (after travel
     * vanilla corrects the vertical speed along the world's Y once more, so the hook is here and not in LivingEntity).
     * Returns false - let the usual chain go on (air - airTravel, surface - ClimbLogic.tryTravel).
     */
    public static boolean specialTravel(Player p, Vec3 input) {
        if (!p.level().isClientSide || !p.isControlledByLocalInstance()) {
            return false; // только свой игрок на клиенте (см. ClimbLogic.tryTravel) / only the local player on the client (see ClimbLogic.tryTravel)
        }
        ClimbState s = ClimbLogic.state(p);
        if (!s.hasCustomGravity() || p.isPassenger() || p.isSpectator() || p.isSleeping() || p.noPhysics) {
            return false;
        }
        if (p.getAbilities().flying) {
            flyTravel(p, s, input);
            return true;
        }
        if (p.isFallFlying()) {
            elytraTravel(p, s);
            return true;
        }
        if ((p.isInWater() || p.isInLava()) && p.isAffectedByFluids()) {
            fluidTravel(p, s, input);
            return true;
        }
        return false;
    }

    /**
     * Скорость от управления (WASD) - как ванильный moveRelative, но вдоль «пола» гравитации.
     * Speed from the controls (WASD) - like the vanilla moveRelative, but along the "floor" of gravity.
     */
    private static Vec3 inputVelocity(Player p, ClimbState s, Vec3 input, float speed, Vec3 up) {
        double lenSq = input.lengthSqr();
        if (lenSq < 1.0E-7) {
            return Vec3.ZERO;
        }
        Vec3 in = (lenSq > 1.0 ? input.normalize() : input).scale(speed);
        Vector3f w = ClimbLogic.localInput(in.x, in.z, p.getYRot());
        s.moveFrame().transform(w);
        Vec3 move = new Vec3(w.x, w.y, w.z);
        // только вдоль «пола», не вверх-вниз по гравитации
        // only along the "floor", not up or down by gravity
        return move.subtract(up.scale(move.dot(up)));
    }

    /**
     * Сдвинуть игрока на его скорость (ванильный move) и вернуть, насколько он реально сдвинулся.
     * Move the player by his speed (vanilla move) and return how far he really moved.
     */
    private static Vec3 moveSelf(Player p, Vec3 v) {
        p.setDeltaMovement(v);
        Vec3 before = p.position();
        p.move(MoverType.SELF, v);
        return p.position().subtract(before);
    }

    /**
     * «Стоит на земле» по своей гравитации: двигался к «полу» и упёрся. Ваниль считает землю только снизу по Y мира.
     * "Standing on ground" by own gravity: was moving to the "floor" and ran into it. Vanilla counts ground only below along
     * the world's Y.
     */
    private static boolean landed(Vec3 asked, Vec3 moved, Vec3 up) {
        double want = asked.dot(up);
        return want < -1.0E-5 && moved.dot(up) > want + 1.0E-5;
    }

    /**
     * Упёрся ли игрок вбок (вдоль «пола») - аналог ванильного horizontalCollision для своей гравитации.
     * Whether the player ran into something sideways (along the "floor") - the counterpart of the vanilla
     * horizontalCollision for own gravity.
     */
    private static boolean blockedAcross(Vec3 asked, Vec3 moved, Vec3 up) {
        Vec3 a = asked.subtract(up.scale(asked.dot(up)));
        Vec3 m = moved.subtract(up.scale(moved.dot(up)));
        return a.lengthSqr() > 1.0E-8 && m.lengthSqr() < a.lengthSqr() * 0.98 - 1.0E-8;
    }

    /**
     * Тяжесть с учётом зелья медленного падения (ваниль: при падении не больше 0.01).
     * Gravity with the slow falling potion counted (vanilla: at most 0.01 when falling).
     */
    private static double gravityValue(Player p, double along) {
        double g = p.getGravity();
        if (along <= 0.0 && p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)) {
            g = Math.min(g, 0.01);
        }
        return g;
    }

    /**
     * Падение в воздухе при своей гравитации (вместо ванильного travel). Ванильные числа: управление 0.02
     * (0.026 с бегом), затухание 0.98 вдоль гравитации и 0.91 поперёк, медленное падение, левитация.
     * Возвращает false, если пусть работает ваниль (лестницы/лианы - там своя ванильная физика).
     * Falling in the air with own gravity (instead of vanilla travel). Vanilla numbers: control 0.02 (0.026 when sprinting),
     * damping 0.98 along gravity and 0.91 across, slow falling, levitation. Returns false to let vanilla work (ladders and
     * vines have their own vanilla physics).
     */
    static boolean airTravel(Player p, ClimbState s, Vec3 input) {
        if (p.isInWater() || p.isInLava() || p.onClimbable()) {
            return false;
        }
        Vec3 up = s.gravityUp();
        float speed = p.isSprinting() ? 0.025999999F : 0.02F;
        Vec3 control = WallJump.flying(s) ? WallJump.airControl(p, s, input, speed, up) : inputVelocity(p, s, input, speed, up);
        Vec3 v = p.getDeltaMovement().add(control);
        Vec3 asked = v; // с какой скоростью летел: после удара игра её обнуляет / at what speed he was flying: after the impact the game resets it
        Vec3 clear = WallJump.moveClear(p, s, v); // 26.12: только что прыгнул с борта корабля / has just jumped off a ship's side
        Vec3 moved = clear != null ? clear : moveSelf(p, v);
        // 22.12: упал на слизь или кровать - подбросит вдоль своей гравитации
        // fell on slime or a bed - it will toss him along his gravity
        boolean bounced = landed(v, moved, up) && UnderFeet.bounce(p, s, v);

        // высота падения по своей гравитации на клиенте (на сервере её считает ServerPlayerMixin)
        // fall height by own gravity on the client (on the server ServerPlayerMixin counts it)
        double fall = -moved.dot(up);
        if (fall > 0.0 && !bounced) {
            p.fallDistance += (float) fall;
        }

        v = p.getDeltaMovement();
        double along = v.dot(up);
        Vec3 across = v.subtract(up.scale(along));
        net.minecraft.world.effect.MobEffectInstance levitation = p.getEffect(net.minecraft.world.effect.MobEffects.LEVITATION);
        if (levitation != null) {
            // левитация тянет к «верху» гравитации
            // levitation pulls to the "up" of gravity
            along += (0.05 * (levitation.getAmplifier() + 1) - along) * 0.2;
        } else {
            along -= gravityValue(p, along);
        }
        p.setDeltaMovement(across.scale(0.91).add(up.scale(along * 0.98)));
        // «земля» при своей гравитации - это прилипание к полу (ищется в tickLocal)
        // "ground" with own gravity is being attached to the floor (searched for in tickLocal)
        p.setOnGround(false);
        // 23.12: летит после прыжка со стены - коснулся ли чего-нибудь телом
        // flying after a wall jump - whether the body touched something
        WallJump.touch(p, s, asked, moved, bounced);
        p.calculateEntityAnimation(false);
        return true;
    }

    /**
     * Полёт креатива при своей гравитации. Ваниль: управление со скоростью полёта (x2 с бегом), затухание 0.91
     * вдоль «пола», а скорость по вертикали каждый тик умножается на 0.6 (без тяжести). Пробел/Shift добавляют
     * скорость по оси гравитации (LocalPlayerMixin переводит туда ванильную прибавку по Y мира).
     * Коснулся «пола» - onGround, и ваниль сама выключает полёт, как при посадке на землю.
     * Creative flight with own gravity. Vanilla: control at the flying speed (x2 when sprinting), damping 0.91 along the
     * "floor", and the vertical speed is multiplied by 0.6 every tick (no gravity). Space/Shift add speed along the gravity
     * axis (LocalPlayerMixin converts the vanilla addition along the world's Y to it). Touched the "floor" - onGround, and
     * vanilla itself turns flying off as when landing.
     */
    private static void flyTravel(Player p, ClimbState s, Vec3 input) {
        Vec3 up = s.gravityUp();
        float fly = p.getAbilities().getFlyingSpeed();
        float speed = p.isSprinting() ? fly * 2.0F : fly;
        Vec3 v0 = p.getDeltaMovement();
        double alongBefore = v0.dot(up);
        Vec3 v = v0.add(inputVelocity(p, s, input, speed, up));
        Vec3 moved = moveSelf(p, v);
        Vec3 after = p.getDeltaMovement();
        Vec3 across = after.subtract(up.scale(after.dot(up))).scale(0.91);
        p.setDeltaMovement(across.add(up.scale(alongBefore * 0.6)));
        p.resetFallDistance();
        p.setOnGround(landed(v, moved, up));
        p.calculateEntityAnimation(false);
    }

    /**
     * Элитры при своей гравитации: ванильная формула полёта, где «вверх» - ось гравитации. Взгляд уже повёрнут
     * рамкой (EntityMixin.calculateViewVector), поэтому фейерверки тоже толкают туда, куда смотришь.
     * Elytra with own gravity: the vanilla flight formula where "up" is the gravity axis. The look is already turned by the
     * frame (EntityMixin.calculateViewVector), so fireworks also push where the player looks.
     */
    private static void elytraTravel(Player p, ClimbState s) {
        Vec3 up = s.gravityUp();
        Vec3 v = p.getDeltaMovement();
        if (v.dot(up) > -0.5 && p.fallDistance > 1.0F) {
            p.fallDistance = 1.0F; // ванильный checkSlowFallDistance / vanilla checkSlowFallDistance
        }
        double g = gravityValue(p, v.dot(up));
        Vec3 look = p.getLookAngle();
        double lookUp = look.dot(up);
        Vec3 lookFlat = look.subtract(up.scale(lookUp));           // взгляд вдоль «пола» / the look along the "floor"
        double pitch = Math.asin(Mth.clamp(-lookUp, -1.0, 1.0));    // наклон взгляда относительно «пола» / tilt of the look relative to the "floor"
        double d1 = lookFlat.length();
        double d3 = v.subtract(up.scale(v.dot(up))).length();      // скорость вдоль «пола» / speed along the "floor"
        double d5 = Math.cos(pitch);
        d5 = d5 * d5 * Math.min(1.0, look.length() / 0.4);
        v = v.add(up.scale(g * (-1.0 + d5 * 0.75)));
        double along = v.dot(up);
        if (along < 0.0 && d1 > 0.0) {
            double d6 = along * -0.1 * d5;
            v = v.add(lookFlat.scale(d6 / d1)).add(up.scale(d6));
        }
        if (pitch < 0.0 && d1 > 0.0) {
            double d10 = d3 * -Math.sin(pitch) * 0.04;
            v = v.add(lookFlat.scale(-d10 / d1)).add(up.scale(d10 * 3.2));
        }
        if (d1 > 0.0) {
            Vec3 flat = v.subtract(up.scale(v.dot(up)));
            v = v.add(lookFlat.scale(d3 / d1).subtract(flat).scale(0.1));
        }
        along = v.dot(up);
        Vec3 across = v.subtract(up.scale(along));
        v = across.scale(0.99F).add(up.scale(along * 0.98F));
        Vec3 moved = moveSelf(p, v);
        double fall = -moved.dot(up);
        if (fall > 0.0) {
            p.fallDistance += (float) fall;
        }
        // коснулся «пола» - сервер, увидев onGround, сам снимет элитры (как в ванили)
        // touched the "floor" - the server, seeing onGround, will stop the elytra itself (as in vanilla)
        p.setOnGround(landed(v, moved, up));
        p.calculateEntityAnimation(true);
    }

    /**
     * Вода и лава при своей гравитации: ванильные формулы, где «вверх» - ось гравитации. Плавание с бегом
     * поднимает/опускает по взгляду относительно «пола»; тонешь медленно в сторону гравитации; у края выпрыгиваешь
     * из воды. Пробел/Shift в воде (jumpInFluid / sinkInFluid) переводятся на ось гравитации в миксинах.
     * Water and lava with own gravity: vanilla formulas where "up" is the gravity axis. Sprint-swimming goes up or down by
     * the look relative to the "floor"; the player sinks slowly in the direction of gravity; at an edge he jumps out of the
     * water. Space/Shift in water (jumpInFluid / sinkInFluid) are converted to the gravity axis in mixins.
     */
    private static void fluidTravel(Player p, ClimbState s, Vec3 input) {
        Vec3 up = s.gravityUp();
        Vec3 v = p.getDeltaMovement();
        boolean falling = v.dot(up) <= 0.0;
        double g = gravityValue(p, v.dot(up));
        boolean jumping = ((com.catstope.gravityclimb.mixin.LivingEntityAccessor) p).gravityApiCat$isJumping();

        // Player.travel: плавание с бегом тянет вдоль взгляда (относительно «пола» гравитации)
        // Player.travel: sprint-swimming pulls along the look (relative to the "floor" of gravity)
        if (p.isSwimming()) {
            double lookUp = p.getLookAngle().dot(up);
            double k = lookUp < -0.2 ? 0.085 : 0.06;
            net.minecraft.core.BlockPos head = net.minecraft.core.BlockPos.containing(p.position().add(up.scale(1.0 - 0.1)));
            if (lookUp <= 0.0 || jumping || !p.level().getBlockState(head).getFluidState().isEmpty()) {
                v = v.add(up.scale((lookUp - v.dot(up)) * k));
            }
        }

        boolean ground = s.attached || p.onGround();
        Vec3 asked;
        Vec3 moved;
        if (p.isInWater()) {
            float slow = p.isSprinting() ? 0.9F : 0.8F;
            float speed = 0.02F;
            float eff = (float) p.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY);
            if (!ground) {
                eff *= 0.5F;
            }
            if (eff > 0.0F) {
                slow += (0.54600006F - slow) * eff;
                speed += (p.getSpeed() - speed) * eff;
            }
            if (p.hasEffect(net.minecraft.world.effect.MobEffects.DOLPHINS_GRACE)) {
                slow = 0.96F;
            }
            speed *= (float) p.getAttributeValue(net.neoforged.neoforge.common.NeoForgeMod.SWIM_SPEED);
            asked = v.add(inputVelocity(p, s, input, speed, up));
            moved = moveSelf(p, asked);
            Vec3 after = p.getDeltaMovement();
            double along = after.dot(up);
            Vec3 across = after.subtract(up.scale(along)).scale(slow);
            along = fluidFalling(p, g, falling, along * 0.8);
            if (blockedAcross(asked, moved, up) && canStepOut(p, across, along, moved, up)) {
                along = 0.3; // у берега - выпрыгнуть из воды / at the shore - jump out of the water
            }
            p.setDeltaMovement(across.add(up.scale(along)));
        } else {
            asked = v.add(inputVelocity(p, s, input, 0.02F, up));
            moved = moveSelf(p, asked);
            Vec3 after = p.getDeltaMovement();
            double along = after.dot(up);
            Vec3 across = after.subtract(up.scale(along));
            if (p.getFluidHeight(net.minecraft.tags.FluidTags.LAVA) <= p.getFluidJumpThreshold()) {
                across = across.scale(0.5);
                along = fluidFalling(p, g, falling, along * 0.8);
            } else {
                across = across.scale(0.5);
                along *= 0.5;
            }
            if (g != 0.0) {
                along -= g / 4.0;
            }
            if (blockedAcross(asked, moved, up) && canStepOut(p, across, along, moved, up)) {
                along = 0.3;
            }
            p.setDeltaMovement(across.add(up.scale(along)));
        }
        p.setOnGround(s.attached || landed(asked, moved, up));
        p.calculateEntityAnimation(false);
    }

    /**
     * Ванильное getFluidFallingAdjustedMovement по оси гравитации: в воде тонешь медленно (g/16 за тик).
     * The vanilla getFluidFallingAdjustedMovement along the gravity axis: in water the player sinks slowly (g/16 per tick).
     */
    private static double fluidFalling(Player p, double g, boolean falling, double along) {
        if (g == 0.0 || p.isSprinting()) {
            return along;
        }
        if (falling && Math.abs(along - 0.005) >= 0.003 && Math.abs(along - g / 16.0) < 0.003) {
            return -0.003;
        }
        return along - g / 16.0;
    }

    /**
     * Ванильная проверка «можно выпрыгнуть на берег»: на 0.6 выше по гравитации есть место.
     * The vanilla check "can jump out onto the shore": there is room 0.6 higher by gravity.
     */
    private static boolean canStepOut(Player p, Vec3 across, double along, Vec3 moved, Vec3 up) {
        Vec3 offset = across.add(up.scale(along + 0.6 - moved.dot(up)));
        return p.level().noCollision(p, p.getBoundingBox().move(offset));
    }

    /**
     * Ваниль прибавляет скорость «вверх/вниз» по Y мира (пробел и Shift в полёте и в воде). При своей гравитации
     * та же прибавка идёт по оси гравитации. before - скорость до прибавки, after - после неё.
     * Vanilla adds "up/down" speed along the world's Y (Space and Shift in flight and in water). With own gravity the same
     * addition goes along the gravity axis. before - the speed before the addition, after - after it.
     */
    public static Vec3 reorientImpulse(Player p, Vec3 before, Vec3 after) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.hasCustomGravity()) {
            return after;
        }
        Vec3 d = after.subtract(before);
        return before.add(d.x, 0.0, d.z).add(s.gravityUp().scale(d.y));
    }

    /**
     * Сервер: высота падения по своей гравитации. Подставляется в ванильный расчёт урона (ServerPlayer.doCheckFallDamage
     * вызывает Player.checkFallDamage) вместо сдвига по Y мира - см. ServerPlayerMixin. Правила те же, что в ванили:
     * путь к «полу» копится в fallDistance, движение от «пола» её сбрасывает (ванильный сброс «сдвинулся вверх по Y мира»
     * в handleMovePlayer при своей гравитации отключён), при касании земли - урон с учётом блока, атрибутов и т.д.
     * Server: fall height by own gravity. Substituted into the vanilla damage computation (ServerPlayer.doCheckFallDamage
     * calls Player.checkFallDamage) instead of the shift along the world's Y - see ServerPlayerMixin. The rules are the same
     * as in vanilla: the path to the "floor" accumulates in fallDistance, movement away from the "floor" resets it (the
     * vanilla reset "moved up the world's Y" in handleMovePlayer is turned off with own gravity), on touching the ground -
     * damage with the block, attributes and so on taken into account.
     */
    public static double fallMovement(Player p, double dx, double dy, double dz, boolean onGround) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.hasCustomGravity()) {
            return DeckJump.serverFall(p, s, dy); // 26.12: над едущим лифтом - высота относительно лифта / above a moving elevator - the height relative to it
        }
        Vec3 up = s.gravityUp();
        double along = dx * up.x + dy * up.y + dz * up.z;
        if (!onGround && along > 0.0) {
            // поднялся «вверх» по своей гравитации - высота падения сначала
            // rose "up" by own gravity - the fall height starts over
            p.resetFallDistance();
        }
        return along;
    }

    /**
     * Сервер: блок «под ногами» по своей гравитации (сено, кровать, слизь смягчают падение через свой fallOn).
     * Null - ванильный блок.
     * Server: the block "underfoot" by own gravity (hay, a bed, slime soften the fall through their fallOn). Null - the
     * vanilla block.
     */
    public static net.minecraft.core.BlockPos fallBlock(Player p) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.hasCustomGravity()) {
            return null;
        }
        // 22.12: блок под всей подошвой (UnderFeet); если под ней пусто - точка под ногами, как раньше
        // the block under the whole sole (UnderFeet); if nothing is under it - the point under the feet, as before
        net.minecraft.core.BlockPos under = s.boxAxis == s.gravity.getOpposite() ? UnderFeet.find(p, s.boxAxis) : null;
        return under != null ? under : net.minecraft.core.BlockPos.containing(p.position().subtract(s.gravityUp().scale(0.2)));
    }

    /**
     * Сервер, каждый тик: «пустота» по своей гравитации. Вверх - выше Settings.voidHeight(); вбок - после
     * Settings.voidFall() блоков непрерывного падения. Урон тот же, что у ванильной пустоты под миром
     * (LivingEntity.onBelowWorld: 4 за тик, источник fellOutOfWorld). При гравитации вниз - обычная ванильная пустота.
     * Server, every tick: the "void" by own gravity. Up - above Settings.voidHeight(); sideways - after Settings.voidFall()
     * blocks of uninterrupted falling. The damage is the same as of the vanilla void under the world
     * (LivingEntity.onBelowWorld: 4 per tick, source fellOutOfWorld). With gravity down - the ordinary vanilla void.
     */
    public static void serverVoidCheck(Player p) {
        ClimbState s = ClimbLogic.state(p);
        if (!s.hasCustomGravity() || !p.isAlive()) {
            return;
        }
        if (s.gravity != Direction.UP && p.getAbilities().flying) {
            // полёт креатива вбок - не падение (ваниль тоже сбрасывает высоту падения в полёте)
            // sideways creative flight is not a fall (vanilla also resets the fall height in flight)
            p.resetFallDistance();
            return;
        }
        boolean inVoid = s.gravity == Direction.UP
                ? p.getY() > com.catstope.gravityclimb.Settings.voidHeight()
                : p.fallDistance > com.catstope.gravityclimb.Settings.voidFall();
        if (inVoid) {
            p.hurt(p.damageSources().fellOutOfWorld(), 4.0F);
        }
    }

}
