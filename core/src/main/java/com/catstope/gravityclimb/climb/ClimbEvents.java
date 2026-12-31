package com.catstope.gravityclimb.climb;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.network.ClimbNetwork;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;

/**
 * Общие игровые события (обе стороны): тик игрока, жемчуг Края, начало видимости игрока,
 * восстановление состояния при входе, возрождении и смене измерения.
 * Common game events (both sides): player tick, ender pearl, a player becoming visible, restoring the state on login,
 * respawn and dimension change.
 */
@EventBusSubscriber(modid = GravityClimb.MODID)
public final class ClimbEvents {
    private ClimbEvents() {}

    /**
     * Начало тика своего игрока на клиенте: запомнить прошлую рамку (для плавной отрисовки).
     * Start of the local player's tick on the client: remember the previous frame (for smooth drawing).
     */
    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        Player p = event.getEntity();
        if (p.level().isClientSide && p.isLocalPlayer()) {
            ClimbLogic.preTickLocal(p, ClimbLogic.state(p));
        }
    }

    /**
     * Конец тика игрока на клиенте: свой игрок - полный расчёт и отправка серверу, чужой - интерполяция.
     * Сервер ничего не считает, только хранит то, что прислал клиент.
     * End of the player's tick on the client: the local player - full computation and sending to the server, others -
     * interpolation. The server computes no climbing movement, it stores what the client has sent; it handles zones, magma,
     * the void and the protection timers.
     */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        if (!p.level().isClientSide) {
            ClimbLogic.holdOnServer(p, ClimbLogic.state(p)); // сервер сам не считает, только хранит то, что прислал клиент / otherwise the server only stores what the client reports
            UnderFeet.updateSink(p, ClimbLogic.state(p)); // высота глаз - как у клиента / eye height - same as on the client
            UnderFeet.step(p); // 22.12: «наступить» на блок под ногами (урон от магмы считает сервер) / step on the block underfoot (magma damage is computed by the server)
            if (p instanceof ServerPlayer sp) {
                com.catstope.gravityclimb.zone.GravityZones.tick(sp); // 23.12: зоны гравитации / gravity zones
            }
            ClimbState st = ClimbLogic.state(p);
            st.wallGrace = Math.max(st.wallGrace - 1, 0);
            st.jumpGrace = Math.max(st.jumpGrace - 1, 0);
            GravityLogic.serverVoidCheck(p); // «пустота» в сторону своей гравитации (небо, бесконечное падение вбок) / the "void" towards custom gravity (sky, endless sideways fall)
            return;
        }
        ClimbState s = ClimbLogic.state(p);
        if (p.isLocalPlayer()) {
            com.catstope.gravityclimb.zone.GravityField.clientTick(p); // 25.12: вход и выход из зоны сразу, не дожидаясь сервера / entering and leaving a zone at once, without waiting for the server
            ClimbLogic.tickLocal(p, s);
            sendIfChanged(p, s);
        } else {
            ClimbLogic.tickRemote(p, s);
        }
        UnderFeet.updateSink(p, s);
    }

    /**
     * Отправить серверу состояние, если оно изменилось (или раз в секунду для надёжности).
     * Send the state to the server if it has changed (or once a second to be safe).
     */
    private static void sendIfChanged(Player p, ClimbState s) {
        s.ticksSinceSend++;
        boolean idle = !s.active() && ClimbState.isIdentity(s.frame) && ClimbState.isIdentity(s.lastSentFrame)
                && ClimbState.isIdentity(s.bodyTilt) && ClimbState.isIdentity(s.lastSentBody)
                && s.boxAxis == Direction.UP && s.lastSentAxis == Direction.UP;
        if (idle) {
            return;
        }
        Quaternionf q = s.frame;
        Quaternionf body = s.bodyInFrame();
        ClimbNetwork.Carrier carrier = ClimbLogic.carrierForNet(p, s);
        byte pose = (byte) p.getPose().id();
        // 27.12: скорость ног - уже без того, что провезла лента или корабль (ClimbLogic.animateLegs)
        // leg speed - already without what a belt or a ship carried (ClimbLogic.animateLegs)
        byte legs = (byte) Math.round(net.minecraft.util.Mth.clamp(p.walkAnimation.speed(), 0.0F, 2.0F) * ClimbState.LEGS_SCALE);
        Vec3 local = carrier.key() != null ? new Vec3(carrier.lx(), carrier.ly(), carrier.lz()) : Vec3.ZERO;
        boolean changed = Math.abs(q.dot(s.lastSentFrame)) < 0.999999F
                || Math.abs(body.dot(s.lastSentBody)) < 0.999999F
                || Math.abs(s.eyeOffset - s.lastSentEye) > 0.005F
                || s.attached != s.lastSentAttached
                || s.boxAxis != s.lastSentAxis
                || pose != s.lastSentPose
                || legs != s.lastSentLegs
                || !java.util.Objects.equals(carrier.key(), s.lastSentCarrier)
                || carrier.axis() != s.lastSentCarrierAxis
                || (carrier.key() != null && local.distanceToSqr(s.lastSentLocal) > 1.0E-6);
        if (changed || s.ticksSinceSend >= 20) {
            PacketDistributor.sendToServer(new ClimbNetwork.StateC2S(s.attached, q.x, q.y, q.z, q.w, s.eyeOffset,
                    (byte) s.boxAxis.get3DDataValue(), carrier, pose, legs, body.x, body.y, body.z, body.w));
            s.lastSentBody.set(body);
            s.lastSentPose = pose;
            s.lastSentLegs = legs;
            s.lastSentCarrier = carrier.key();
            s.lastSentCarrierAxis = carrier.axis();
            s.lastSentLocal = local;
            s.lastSentAxis = s.boxAxis;
            s.lastSentFrame.set(q);
            s.lastSentEye = s.eyeOffset;
            s.lastSentAttached = s.attached;
            s.ticksSinceSend = 0;
        }
    }

    /**
     * 22.12: урон от падения при другой силе гравитации - по скорости удара, а не по числу блоков: заменяем высоту на ту,
     * с которой в ванилле падают с такой же скоростью. Всё остальное (сено, зачарования, зелья) считает ваниль.
     * Fall damage with another gravity strength - by the impact speed, not by the number of blocks: the height is replaced
     * with the one from which vanilla players fall at the same speed. Everything else (hay, enchantments, potions) is
     * computed by vanilla.
     */
    @SubscribeEvent
    public static void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        if (event.getEntity() instanceof Player p) {
            // 25.12: ухватился за стену, а не упал на пол своей гравитации - урон частичный, сразу после прыжка - никакого
            // grabbed a wall instead of falling on the floor of his gravity - partial damage; right after a jump - none
            ClimbState s = ClimbLogic.state(p);
            if (s.enabled && s.attached && s.boxAxis != s.gravity.getOpposite()) {
                event.setDamageMultiplier(event.getDamageMultiplier()
                        * (s.jumpGrace > 0 ? 0.0F : com.catstope.gravityclimb.Settings.wallGrabDamage()));
            }
            double strength = GravityLogic.getStrength(p);
            if (Math.abs(strength - 1.0) > 1.0E-6) {
                event.setDistance((float) OwnDown.vanillaFallHeight(event.getDistance(), strength));
            }
        } else { // мобы: сила зоны или своя / mobs: strength of the zone or their own
            com.catstope.gravityclimb.zone.GravityField.Pull pull = com.catstope.gravityclimb.zone.GravityField.of(event.getEntity());
            if (pull != null && Math.abs(pull.strength() - 1.0) > 1.0E-6) {
                event.setDistance((float) OwnDown.vanillaFallHeight(event.getDistance(), pull.strength()));
            }
        }
    }

    /**
     * Жемчуг Края: ставим игрока вплотную к грани, в которую попал жемчуг, и просим клиента в ближайшие полсекунды
     * ухватиться за поверхность с запасом.
     * 29.12: ваниль берёт место жемчуга до его последнего шага, а это до 1.5 блока от стены: мод не дотягивался, и игрок
     * иногда падал. Берём настоящую точку попадания, а чтобы не оказаться в блоках, отодвигаемся от грани.
     * Ender pearl: put the player right next to the face the pearl hit and ask the client to grab a surface with a larger
     * reach for the next half a second. Vanilla takes the pearl's place before its last step, up to 1.5 blocks away from the
     * wall: the mod could not reach it and the player sometimes fell. We take the real hit point and, so as not to end up in
     * blocks, move away from the face.
     */
    @SubscribeEvent
    public static void onEnderPearl(EntityTeleportEvent.EnderPearl event) {
        ServerPlayer sp = event.getPlayer();
        if (!ClimbLogic.state(sp).active()) {
            return;
        }
        // урон от жемчуга заставляет сервер заново прислать нашу скорость, и игрока относит, не дав прилипнуть: хватаемся с
        // запасом
        // the pearl's damage makes the server resend our motion and we drift off before sticking: grab generously
        PacketDistributor.sendToPlayer(sp, new ClimbNetwork.GrabS2C(10));
        ClimbLogic.letGoForPearl(sp, ClimbLogic.state(sp)); // 29.12: отцепить от постройки / let go of the structure
        Vec3 t = event.getTarget();
        double w = sp.getBbWidth(), h = sp.getBbHeight();
        Level level = sp.level();
        Direction face = null;
        if (event.getHitResult() instanceof BlockHitResult bhr) {
            face = bhr.getDirection();
            Vec3 hit = bhr.getLocation();
            // точка далеко от жемчуга - это координаты блоков внутри корабля Sable, а не место в мире: её не берём
            // a point far from the pearl is in the coordinates of a Sable ship's blocks, not a place in the world: not used
            // без /climb (только своя гравитация) прилипания к стенам нет - остаётся ванильная точка
            // without /climb (own gravity only) there is no sticking to walls - the vanilla point stays
            if (ClimbLogic.state(sp).enabled && hit.distanceToSqr(t) < 16.0) {
                t = hit;
            }
        }
        AABB at = ClimbLogic.orientedBox(t, ClimbLogic.state(sp).boxAxis, w, h);
        Vec3 off = freeOffset(sp, level, at, face, w, h);
        if (off != null) {
            event.setTargetX(t.x + off.x);
            event.setTargetY(t.y + off.y);
            event.setTargetZ(t.z + off.z);
        } // иначе места нет - остаётся ванильная точка / otherwise there is no room - the vanilla point stays
    }

    /**
     * 31.12: ветер (заряд ветра, вихрь) толкает к голове игрока. Ваниль берёт высоту глаз, но X и Z от ног, и на стене толчок
     * выходил вдоль неё, а не от неё. Сила прежняя, меняется только направление. Динамит и криперы - как были.
     * Wind (a wind charge, a breeze) pushes towards the player's head. Vanilla takes the eye height, but X and Z of the feet,
     * and on a wall the push went along it, not away from it. The strength is the same, only the direction changes. TNT and
     * creepers are left as they were.
     */
    @SubscribeEvent
    public static void onWindPush(net.neoforged.neoforge.event.level.ExplosionKnockbackEvent event) {
        if (event.getAffectedEntity() instanceof Player p
                && event.getExplosion().getBlockInteraction() == net.minecraft.world.level.Explosion.BlockInteraction.TRIGGER_BLOCK
                && ClimbLogic.state(p).boxAxis != Direction.UP) {
            Vec3 dir = p.getEyePosition().subtract(event.getExplosion().center());
            if (dir.lengthSqr() > 1.0E-6) {
                event.setKnockbackVelocity(dir.normalize().scale(event.getKnockbackVelocity().length()));
            }
        }
    }

    /**
     * Насколько сдвинуть хитбокс, чтобы он не был в блоках; null - места рядом нет. Сначала прямо от грани, в которую попали.
     * Если мешает что-то ещё (угол, низкий потолок) - на полширины от грани и оттуда в стороны, но не сквозь саму грань.
     * How far to move the hitbox so that it is not inside blocks; null - no room nearby. First straight away from the face
     * that was hit. If something else is in the way (a corner, a low ceiling) - half the width away from the face and from
     * there to the sides, but not through the face itself.
     */
    private static Vec3 freeOffset(ServerPlayer sp, Level level, AABB at, Direction face, double w, double h) {
        if (level.noCollision(sp, at)) {
            return Vec3.ZERO;
        }
        double far = Math.max(w, h) + 0.1;
        Vec3 base = Vec3.ZERO;
        if (face != null) {
            Vec3 n = ClimbLogic.axisVec(face);
            for (double dist = 0.05; dist <= far; dist += 0.05) {
                if (level.noCollision(sp, at.move(n.scale(dist)))) {
                    return n.scale(dist);
                }
            }
            base = n.scale(w * 0.5 + 0.01);
        }
        for (double dist = 0.0; dist <= far; dist += 0.05) {
            for (Direction d : Direction.values()) {
                if (face != null && d == face.getOpposite()) {
                    continue;
                }
                Vec3 off = base.add(ClimbLogic.axisVec(d).scale(dist));
                if (level.noCollision(sp, at.move(off))) {
                    return off;
                }
            }
        }
        return null;
    }

    /**
     * Игрок вошёл в мир. Сервер уже прочитал его состояние из файла (PlayerMixin), а клиент создал
     * игрока с нуля и ничего не помнит - отправляем ему состояние целиком, чтобы он остался на стене/потолке.
     * The player entered the world. The server has already read his state from the file (PlayerMixin), but the client
     * created the player from scratch and remembers nothing - send him the whole state, so that he stays on the wall or
     * ceiling.
     */
    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        ClimbLogic.state(sp).wallGrace = 40; // 25.12: пока клиент получает повороты (свой и лодки), в блоках не душит / no suffocation in blocks while the client receives the turns (his own and the boat's)
        com.catstope.gravityclimb.zone.GravityZones.sendTo(sp); // раньше состояния: клиент сразу поймёт, что он в зоне / before the state: the client knows at once that he is in a zone
        if (ClimbLogic.state(sp).isVisualActive() || ClimbLogic.state(sp).zone != null) {
            ClimbNetwork.sendRestore(sp);
        }
    }

    /**
     * Сервер создал нового игрока (возрождение после смерти или выход из Энда): режим лазания
     * сохраняется, а поза начинается заново - ровно, как в ванилле.
     * The server created a new player (respawn after death or leaving the End): the climbing mode is kept, and the pose
     * starts anew - straight, as in vanilla.
     */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        ClimbState old = ClimbLogic.state(event.getOriginal());
        if (old.enabled) {
            ClimbLogic.setEnabled(event.getEntity(), true);
        }
        // гравитация (направление и сила) остаётся после смерти и выхода из Энда; поза начинается заново - ровно,
        // и рамка сама повернётся к «верху» гравитации, пока игрок падает в её сторону
        // gravity (direction and strength) is kept after death and leaving the End; the pose starts anew - straight, and the
        // frame turns to the "up" of gravity by itself while the player falls towards it
        GravityLogic.copy(event.getOriginal(), event.getEntity());
    }

    /**
     * Игрок возродился: клиент тоже создал игрока заново - сообщить ему, что режим включён.
     * The player respawned: the client created the player anew too - tell him that the mode is on.
     */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer watcher) {
            com.catstope.gravityclimb.zone.GravityZones.sendTo(watcher);
        }
        if (event.getEntity() instanceof ServerPlayer sp && ClimbLogic.state(sp).isVisualActive()) {
            ClimbNetwork.sendRestore(sp);
        }
    }

    /**
     * Смена измерения (портал): игрок появляется на новом месте стоя, поэтому поза сбрасывается
     * в ванильную (режим остаётся). Клиент создал игрока заново - отправляем ему состояние.
     * Dimension change (portal): the player appears at the new place standing, so the pose is reset to vanilla (the mode is
     * kept). The client created the player anew - send him the state.
     */
    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) {
            return;
        }
        ClimbState s = ClimbLogic.state(sp);
        com.catstope.gravityclimb.zone.GravityZones.sendTo(sp); // в другом измерении свои зоны / another dimension has its own zones
        if (GravityLogic.applyZone(sp, null)) { // зона осталась в прошлом измерении / the zone stayed in the previous dimension
            ClimbNetwork.broadcastMode(sp);
        }
        if (!s.isVisualActive()) {
            return;
        }
        s.resetOrientation();
        if (s.boxAxis != Direction.UP) {
            s.boxAxis = Direction.UP;
            sp.setPos(sp.position()); // перестроить хитбокс вертикально; точка ног остаётся на месте / rebuild the hitbox upright; the feet point stays in place
        }
        s.eyeOffset = ClimbLogic.fullEyeOffset(sp);
        s.prevEyeOffset = s.eyeOffset;
        ClimbNetwork.sendRestore(sp);
        ClimbNetwork.broadcastMode(sp);
    }

    /**
     * Игрок начал видеть другого - сразу отправить ему состояние лазания того игрока.
     * A player started to see another one - send him that player's climbing state at once.
     */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer receiver && event.getTarget() instanceof Player target) {
            ClimbNetwork.sendTo(receiver, target);
        } else if (event.getEntity() instanceof ServerPlayer receiver) {
            ClimbNetwork.sendPullTo(receiver, event.getTarget()); // 25.12: своя гравитация предмета, вагонетки... / own gravity of an item, a minecart...
        }
    }
}
