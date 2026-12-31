package com.catstope.gravityclimb.network;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.ClimbState;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.climb.MovingSurface;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.joml.Quaternionf;

/**
 * Сетевые пакеты:
 *  - StateC2S: клиент сообщает серверу свою ориентацию (рамка, прилип ли, высота глаз, ось хитбокса);
 *  - SyncS2C: сервер рассылает состояние игрока (режим и ориентацию) ему самому и тем, кто его видит;
 *  - GrabS2C: «ты только что прыгнул жемчугом - ухватись за поверхность»;
 *  - RestoreS2C: «вот твоё состояние целиком» - при входе в мир, возрождении и смене измерения
 *    (клиент в этих случаях создаёт игрока заново и сам ничего не помнит).
 * Обработчики используют только общие классы, поэтому безопасны на выделенном сервере.
 *
 * Network packets:
 *  - StateC2S: the client tells the server its orientation (frame, attached or not, eye height, hitbox axis);
 *  - SyncS2C: the server sends a player's state (mode and orientation) to him and to those who see him;
 *  - GrabS2C: "you have just teleported with a pearl - grab a surface";
 *  - RestoreS2C: "here is your whole state" - on entering the world, respawn and dimension change
 *    (in these cases the client creates the player anew and remembers nothing itself).
 * ZonesS2C carries gravity zones, PullS2C - own gravity of entities. The handlers use only common classes, so they are safe
 * on a dedicated server.
 */
public final class ClimbNetwork {
    private ClimbNetwork() {}

    // 13: убран DebugS2C (подробный лог теперь в настройках)
    // 12: поза и скорость ног в StateC2S, скорость ног в SyncS2C; 11: DebugS2C
    // 10: PullS2C.first; 9: «верх» лодки в PullS2C; 8: своя гравитация сущностей (PullS2C); 7: зоны получают все, в
    // SyncS2C/RestoreS2C своя гравитация (без зоны); 6: зоны гравитации (ZonesS2C); 5: ось повёрнутого хитбокса в
    // Carrier; 4: направление гравитации
    // 13: DebugS2C removed (the detailed log is in the settings now)
    // 12: pose and leg speed in StateC2S, leg speed in SyncS2C; 11: DebugS2C
    // 10: PullS2C.first; 9: a boat's "up" in PullS2C; 8: own gravity of entities (PullS2C); 7: everyone receives zones,
    // own gravity (without a zone) in SyncS2C/RestoreS2C; 6: gravity zones (ZonesS2C); 5: turned hitbox axis in Carrier;
    // 4: gravity direction
    // 15: рамка модели в StateC2S и SyncS2C / the model's frame in StateC2S and SyncS2C
    private static final String VERSION = "15";

    /**
     * Регистрация всех пакетов (вызывается NeoForge при запуске).
     * Registers all packets (called by NeoForge on startup).
     */
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(VERSION);
        registrar.playToServer(StateC2S.TYPE, StateC2S.CODEC, ClimbNetwork::handleState);
        registrar.playToClient(SyncS2C.TYPE, SyncS2C.CODEC, ClimbNetwork::handleSync);
        registrar.playToClient(ZonesS2C.TYPE, ZonesS2C.CODEC, (msg, ctx) -> clientZones = msg);
        registrar.playToClient(PullS2C.TYPE, PullS2C.CODEC, ClimbNetwork::handlePull);
        registrar.playToClient(GrabS2C.TYPE, GrabS2C.CODEC, ClimbNetwork::handleGrab);
        registrar.playToClient(RestoreS2C.TYPE, RestoreS2C.CODEC, ClimbNetwork::handleRestore);
    }

    // ------------------------------------------------------------------------------------------

    /**
     * Клиент -> сервер: моя ориентация.
     * Client -> server: my orientation.
     */
    public record StateC2S(boolean attached, float qx, float qy, float qz, float qw, float eye, byte axis, Carrier carrier,
                           byte pose, byte legs, float bx, float by, float bz, float bw)
            implements CustomPacketPayload {
        public static final Type<StateC2S> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "climb_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StateC2S> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.attached);
                    buf.writeFloat(p.qx);
                    buf.writeFloat(p.qy);
                    buf.writeFloat(p.qz);
                    buf.writeFloat(p.qw);
                    buf.writeFloat(p.eye);
                    buf.writeByte(p.axis);
                    Carrier.write(buf, p.carrier);
                    buf.writeByte(p.pose);
                    buf.writeByte(p.legs);
                    buf.writeFloat(p.bx);
                    buf.writeFloat(p.by);
                    buf.writeFloat(p.bz);
                    buf.writeFloat(p.bw);
                },
                buf -> new StateC2S(buf.readBoolean(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                        buf.readByte(), Carrier.read(buf), buf.readByte(), buf.readByte(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * К какой движущейся структуре прилип игрок: её сетевой номер (-1 - ни к какой), точка центра кубика
     * у ног и рамка в координатах структуры.
     * Which moving structure the player is attached to: its network id (-1 - none), the point of the foot cube centre and
     * the frame in the structure's coordinates.
     */
    public record Carrier(MovingSurface.NetKey key, double lx, double ly, double lz, float qx, float qy, float qz, float qw,
                          byte axis) {
        public static final Carrier NONE = new Carrier(null, 0, 0, 0, 0, 0, 0, 1, (byte) 1);

        /**
         * Записать в пакет (без структуры - один байт).
         * Write to a packet (without a structure - one byte).
         */
        static void write(RegistryFriendlyByteBuf buf, Carrier c) {
            buf.writeByte(c.key == null ? 0 : c.key.type());
            if (c.key != null) {
                buf.writeLong(c.key.a());
                buf.writeLong(c.key.b());
                buf.writeDouble(c.lx);
                buf.writeDouble(c.ly);
                buf.writeDouble(c.lz);
                buf.writeFloat(c.qx);
                buf.writeFloat(c.qy);
                buf.writeFloat(c.qz);
                buf.writeFloat(c.qw);
                // 21.12: вдоль какой оси штуки вытянут повёрнутый хитбокс
                // along which axis of the contraption the turned hitbox is stretched
                buf.writeByte(c.axis);
            }
        }

        /**
         * Прочитать из пакета.
         * Read from a packet.
         */
        static Carrier read(RegistryFriendlyByteBuf buf) {
            int type = buf.readByte();
            if (type == 0) {
                return NONE;
            }
            MovingSurface.NetKey key = new MovingSurface.NetKey(type, buf.readLong(), buf.readLong());
            return new Carrier(key, buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte());
        }

        /**
         * Из того, что сервер запомнил от клиента.
         * From what the server remembered from the client.
         */
        static Carrier fromNet(ClimbState s) {
            if (s.netCarrierKey == null) {
                return NONE;
            }
            Quaternionf q = s.netCarrierFrame;
            return new Carrier(s.netCarrierKey, s.netCarrierLocal.x, s.netCarrierLocal.y, s.netCarrierLocal.z, q.x, q.y, q.z, q.w,
                    (byte) s.netCarrierAxis.get3DDataValue());
        }

        /**
         * Сохранить в состояние игрока (с проверкой на мусор).
         * Store in the player's state (with a check for garbage).
         */
        void store(ClimbState s) {
            Quaternionf q = new Quaternionf(qx, qy, qz, qw);
            boolean ok = key != null && Double.isFinite(lx) && Double.isFinite(ly) && Double.isFinite(lz)
                    && Float.isFinite(q.x) && Float.isFinite(q.y) && Float.isFinite(q.z) && Float.isFinite(q.w) && q.lengthSquared() > 1.0E-6F;
            if (!ok) {
                s.netCarrierKey = null;
                return;
            }
            s.netCarrierKey = key;
            s.netCarrierLocal = new net.minecraft.world.phys.Vec3(lx, ly, lz);
            s.netCarrierFrame.set(q.normalize());
            s.netCarrierAxis = Direction.from3DDataValue(axis);
        }
    }

    /**
     * Сервер -> клиент: состояние игрока entityId.
     * Server -> client: the state of the player entityId.
     */
    public record SyncS2C(int entityId, boolean enabled, boolean attached, float qx, float qy, float qz, float qw, float eye, byte axis,
                          Carrier carrier, byte gravity, byte ownGravity, double ownStrength, byte legs,
                          float bx, float by, float bz, float bw) implements CustomPacketPayload {
        public static final Type<SyncS2C> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "climb_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SyncS2C> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entityId);
                    buf.writeBoolean(p.enabled);
                    buf.writeBoolean(p.attached);
                    buf.writeFloat(p.qx);
                    buf.writeFloat(p.qy);
                    buf.writeFloat(p.qz);
                    buf.writeFloat(p.qw);
                    buf.writeFloat(p.eye);
                    buf.writeByte(p.axis);
                    Carrier.write(buf, p.carrier);
                    buf.writeByte(p.gravity);
                    buf.writeByte(p.ownGravity);
                    buf.writeDouble(p.ownStrength);
                    buf.writeByte(p.legs);
                    buf.writeFloat(p.bx);
                    buf.writeFloat(p.by);
                    buf.writeFloat(p.bz);
                    buf.writeFloat(p.bw);
                },
                buf -> new SyncS2C(buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte(),
                        Carrier.read(buf), buf.readByte(), buf.readByte(), buf.readDouble(), buf.readByte(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));

        /**
         * Собрать пакет из текущего состояния игрока.
         * Build a packet from the player's current state.
         */
        public static SyncS2C of(Player p) {
            ClimbState s = ClimbLogic.state(p);
            Quaternionf q = s.frame;
            return new SyncS2C(p.getId(), s.enabled, s.attached, q.x, q.y, q.z, q.w, s.eyeOffset, (byte) s.boxAxis.get3DDataValue(),
                    Carrier.fromNet(s), (byte) s.gravity.get3DDataValue(),
                    (byte) GravityLogic.ownGravity(p).get3DDataValue(), GravityLogic.ownStrength(p), s.netLegs,
                    s.netBody.x, s.netBody.y, s.netBody.z, s.netBody.w);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Клиент: зоны измерения (null - ещё не пришли). По ним считает GravityField; ZoneRenderer рисует, если shown.
     * Client: zones of the dimension (null - have not arrived yet). GravityField computes by them; ZoneRenderer draws them
     * if shown.
     */
    public static volatile ZonesS2C clientZones;

    /**
     * Сервер -> клиент: все зоны гравитации измерения; shown - рисовать ли их границы.
     * Server -> client: all gravity zones of the dimension; shown - whether to draw their borders.
     */
    public record ZonesS2C(boolean shown, ResourceLocation dimension, java.util.List<com.catstope.gravityclimb.zone.GravityZone> zones)
            implements CustomPacketPayload {
        public static final Type<ZonesS2C> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "gravity_zones"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZonesS2C> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.shown);
                    buf.writeResourceLocation(p.dimension);
                    buf.writeVarInt(p.zones.size());
                    p.zones.forEach(z -> z.write(buf));
                },
                buf -> {
                    boolean shown = buf.readBoolean();
                    ResourceLocation dimension = buf.readResourceLocation();
                    int n = buf.readVarInt();
                    java.util.List<com.catstope.gravityclimb.zone.GravityZone> zones = new java.util.ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        zones.add(com.catstope.gravityclimb.zone.GravityZone.read(buf));
                    }
                    return new ZonesS2C(shown, dimension, zones);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Сервер: отправить игроку зоны.
     * Server: send the zones to a player.
     */
    public static void sendZones(ServerPlayer sp, boolean shown, java.util.Collection<com.catstope.gravityclimb.zone.GravityZone> zones) {
        PacketDistributor.sendToPlayer(sp, new ZonesS2C(shown, sp.level().dimension().location(),
                java.util.List.copyOf(zones)));
    }

    /**
     * Сервер -> клиент: своя гравитация сущности (не игрока), без учёта зон, и «верх» лодки или вагонетки.
     * Server -> client: own gravity of an entity (not a player), without zones, and the "up" of a boat or minecart.
     */
    public record PullS2C(int entityId, byte direction, double strength, byte up, boolean first) implements CustomPacketPayload {
        public static final Type<PullS2C> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "entity_pull"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PullS2C> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeVarInt(p.entityId);
                    buf.writeByte(p.direction);
                    buf.writeDouble(p.strength);
                    buf.writeByte(p.up);
                    buf.writeBoolean(p.first);
                },
                buf -> new PullS2C(buf.readVarInt(), buf.readByte(), buf.readDouble(), buf.readByte(), buf.readBoolean()));

        /**
         * first - игрок только начал видеть сущность.
         * first - the player has only just started to see the entity.
         */
        static PullS2C of(Entity e, boolean first) {
            com.catstope.gravityclimb.zone.GravityField.Pull own = com.catstope.gravityclimb.zone.GravityField.own(e);
            Direction up = com.catstope.gravityclimb.zone.VehicleGravity.up(e);
            return new PullS2C(e.getId(), (byte) (own == null ? Direction.DOWN : own.direction()).get3DDataValue(),
                    own == null ? 1.0 : own.strength(), (byte) (up == null ? Direction.UP : up).get3DDataValue(), first);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handlePull(PullS2C msg, IPayloadContext ctx) {
        Player self = ctx.player();
        Entity e = self == null ? null : self.level().getEntity(msg.entityId);
        if (e != null) {
            com.catstope.gravityclimb.zone.GravityField.setOwn(e, gravityOf(msg.direction), msg.strength);
            com.catstope.gravityclimb.zone.VehicleGravity.receive(e, msg.up >= 0 && msg.up < 6 ? Direction.from3DDataValue(msg.up) : Direction.UP, msg.first);
        }
    }

    /**
     * Сервер: своя гравитация сущности изменилась - всем, кто её видит.
     * Server: an entity's own gravity changed - to everyone who sees it.
     */
    public static void sendPull(Entity e) {
        if (e.isAddedToLevel()) {
            PacketDistributor.sendToPlayersTrackingEntity(e, PullS2C.of(e, false));
        }
    }

    /**
     * Сервер: игрок начал видеть сущность.
     * Server: a player started to see an entity.
     */
    public static void sendPullTo(ServerPlayer receiver, Entity e) {
        if (com.catstope.gravityclimb.zone.GravityField.own(e) != null || com.catstope.gravityclimb.zone.VehicleGravity.up(e) != null) {
            PacketDistributor.sendToPlayer(receiver, PullS2C.of(e, true));
        }
    }

    /**
     * Сервер -> клиент: после жемчуга ухватиться за поверхность (ticks - сколько тиков помогать).
     * Server -> client: grab a surface after a pearl (ticks - for how many ticks to help).
     */
    public record GrabS2C(int ticks) implements CustomPacketPayload {
        public static final Type<GrabS2C> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "climb_grab"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GrabS2C> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeVarInt(p.ticks),
                buf -> new GrabS2C(buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Сервер -> клиент (самому игроку): полное состояние лазания и точная позиция ног.
     * Клиент принимает его как своё, хотя обычно свою ориентацию считает сам.
     * Server -> client (the player himself): the full climbing state and the exact feet position. The client accepts it as
     * its own, although it usually computes its orientation itself.
     */
    public record RestoreS2C(boolean enabled, boolean attached, float qx, float qy, float qz, float qw, float eye, byte axis,
                             double x, double y, double z, byte gravity, byte ownGravity, double ownStrength) implements CustomPacketPayload {
        public static final Type<RestoreS2C> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(GravityClimb.MODID, "climb_restore"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RestoreS2C> CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.enabled);
                    buf.writeBoolean(p.attached);
                    buf.writeFloat(p.qx);
                    buf.writeFloat(p.qy);
                    buf.writeFloat(p.qz);
                    buf.writeFloat(p.qw);
                    buf.writeFloat(p.eye);
                    buf.writeByte(p.axis);
                    buf.writeDouble(p.x);
                    buf.writeDouble(p.y);
                    buf.writeDouble(p.z);
                    buf.writeByte(p.gravity);
                    buf.writeByte(p.ownGravity);
                    buf.writeDouble(p.ownStrength);
                },
                buf -> new RestoreS2C(buf.readBoolean(), buf.readBoolean(),
                        buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte(),
                        buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readByte(),
                        buf.readByte(), buf.readDouble()));

        /**
         * Собрать пакет из текущего состояния игрока на сервере.
         * Build a packet from the player's current state on the server.
         */
        public static RestoreS2C of(Player p) {
            ClimbState s = ClimbLogic.state(p);
            Quaternionf q = s.frame;
            return new RestoreS2C(s.enabled, s.attached, q.x, q.y, q.z, q.w, s.eyeOffset, (byte) s.boxAxis.get3DDataValue(),
                    p.getX(), p.getY(), p.getZ(), (byte) s.gravity.get3DDataValue(),
                    (byte) GravityLogic.ownGravity(p).get3DDataValue(), GravityLogic.ownStrength(p));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ------------------------------------------------------------------------------------------
    // обработчики (главный поток)
    // handlers (main thread)

    /**
     * Сервер получил ориентацию: проверить числа, сохранить, повернуть хитбокс так же, как клиент
     * (до прихода пакета позиции), остановить элитры при захвате стены, разослать остальным.
     * The server received an orientation: check the numbers, store it, turn the hitbox the same way as the client (before
     * the position packet arrives), stop the elytra on grabbing a wall, send it to the others.
     */
    private static void handleState(StateC2S msg, IPayloadContext ctx) {
        if (!(ctx.player() instanceof ServerPlayer sp)) {
            return;
        }
        ClimbState s = ClimbLogic.state(sp);
        Quaternionf q = new Quaternionf(msg.qx, msg.qy, msg.qz, msg.qw);
        if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w) || q.lengthSquared() < 1.0E-6F) {
            return;
        }
        q.normalize();
        s.prevFrame.set(s.frame);
        s.frame.set(q);
        storeBody(s, msg.bx, msg.by, msg.bz, msg.bw);
        boolean held = s.attached;
        s.attached = s.active() && msg.attached;
        Direction axis = Direction.from3DDataValue(msg.axis);
        if (s.enabled && held && !s.attached) { // 25.12: прыгнул со стены или потолка (или сорвался) / jumped off a wall or ceiling (or fell off)
            s.jumpGrace = com.catstope.gravityclimb.Settings.wallGraceTicks();
            s.wallGrace = s.jumpGrace;
        }
        if (s.enabled && axis != s.boxAxis) {
            // переворот: глаза на миг проходят сквозь блок, клиент это сглаживает, а сервер нет
            // a flip: the eyes pass through a block for a moment, the client smooths this out and the server does not
            s.wallGrace = com.catstope.gravityclimb.Settings.wallGraceTicks();
        }
        if (axis != s.boxAxis) {
            // тот же расчёт, что у клиента, до прихода его пакета позиции
            // same maths as the client, before its position packet arrives
            ClimbLogic.switchAxis(sp, s, axis);
        }
        if (s.attached && sp.isFallFlying()) {
            sp.stopFallFlying(); // влетел в стену на элитрах и ухватился за неё / flew into a wall with elytra and grabbed it
        }
        s.prevEyeOffset = s.eyeOffset;
        s.eyeOffset = Mth.clamp(Float.isFinite(msg.eye) ? msg.eye : 1.32F, 0.0F, 4.0F);
        msg.carrier.store(s);
        s.netPose = net.minecraft.world.entity.Pose.BY_ID.apply(msg.pose); // неизвестный номер - «стоя» / an unknown number - standing
        s.netLegs = legsOf(msg.legs);
        PacketDistributor.sendToPlayersTrackingEntity(sp, SyncS2C.of(sp));
    }

    /**
     * Клиент: включить «помощь в захвате» после жемчуга.
     * Client: turn on "grab assist" after a pearl.
     */
    private static void handleGrab(GrabS2C msg, IPayloadContext ctx) {
        Player self = ctx.player();
        if (self != null) {
            ClimbState s = ClimbLogic.state(self);
            ClimbLogic.letGoForPearl(self, s); // 29.12: отцепиться от постройки, иначе вернёт на неё / let go of the structure, otherwise it takes him back
            s.grabAssistTicks = Math.max(s.grabAssistTicks, Math.min(msg.ticks, 40));
            s.jumpCooldown = 0;
        }
    }

    /**
     * Клиент: восстановить своё состояние, присланное сервером (вход в мир, возрождение, смена измерения).
     * Порядок важен: сначала ось хитбокса, потом режим (он перестраивает размеры), потом рамка и позиция.
     * Позицию ставим заново: до прихода пакета ванильная гравитация могла успеть сдвинуть игрока вниз.
     * Client: restore the own state sent by the server (entering the world, respawn, dimension change). The order matters:
     * first the hitbox axis, then the mode (it rebuilds the dimensions), then the frame and the position. The position is
     * set again: before the packet arrived vanilla gravity could have moved the player down.
     */
    private static void handleRestore(RestoreS2C msg, IPayloadContext ctx) {
        Player self = ctx.player();
        if (self == null) {
            return;
        }
        ClimbState s = ClimbLogic.state(self);
        s.boxAxis = Direction.from3DDataValue(msg.axis);
        ClimbLogic.setEnabled(self, msg.enabled);
        GravityLogic.setGravity(self, gravityOf(msg.gravity));
        Quaternionf q = new Quaternionf(msg.qx, msg.qy, msg.qz, msg.qw);
        if (!Float.isFinite(q.x) || !Float.isFinite(q.y) || !Float.isFinite(q.z) || !Float.isFinite(q.w) || q.lengthSquared() < 1.0E-6F) {
            q.identity();
        }
        q.normalize();
        s.frame.set(q);
        // без анимации поворота: игрок сразу в той же позе, что и до выхода
        // no turning animation: the player is at once in the same pose as before leaving
        s.prevFrame.set(q);
        s.attached = s.active() && msg.attached;
        s.surfaceNormal = s.attached ? s.up() : s.gravityUp();
        if (Float.isFinite(msg.eye) && msg.eye > 0.0F) {
            s.eyeOffset = Math.min(msg.eye, 4.0F);
            s.prevEyeOffset = s.eyeOffset;
        }
        s.lockedTarget = null;
        s.lockTicks = 0;
        s.jumpCooldown = 0;
        if (s.attached) {
            s.grabAssistTicks = Math.max(s.grabAssistTicks, 10); // ухватиться за поверхность с запасом / grab a surface with a larger reach
        }
        if (Double.isFinite(msg.x) && Double.isFinite(msg.y) && Double.isFinite(msg.z)) {
            self.setPos(msg.x, msg.y, msg.z); // заодно перестраивает хитбокс по новой оси / rebuilds the hitbox along the new axis as well
            self.setOldPosAndRot();
        } else {
            self.setPos(self.position());
        }
        self.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        self.resetFallDistance();
        com.catstope.gravityclimb.zone.GravityField.clientAdopt(self, gravityOf(msg.ownGravity), msg.ownStrength);
    }

    /**
     * Клиент получил состояние игрока: режим для всех, ориентацию и ось хитбокса - только для чужих
     * (свою ориентацию клиент считает сам).
     * The client received a player's state: the mode for everyone, the orientation and the hitbox axis - only for others
     * (the client computes its own orientation itself).
     */
    private static void handleSync(SyncS2C msg, IPayloadContext ctx) {
        Player self = ctx.player();
        if (self == null) {
            return;
        }
        Entity e = self.level().getEntity(msg.entityId);
        if (!(e instanceof Player p)) {
            return;
        }
        ClimbLogic.setEnabled(p, msg.enabled);
        if (p == self) {
            com.catstope.gravityclimb.zone.GravityField.clientOwn(p, gravityOf(msg.ownGravity), msg.ownStrength, gravityOf(msg.gravity));
            return; // свой игрок считает ориентацию сам / the local player simulates its own orientation
        }
        GravityLogic.setGravity(p, gravityOf(msg.gravity)); // гравитацию чужого игрока задаёт сервер / the server sets the gravity of another player
        ClimbState s = ClimbLogic.state(p);
        Quaternionf q = new Quaternionf(msg.qx, msg.qy, msg.qz, msg.qw);
        if (q.lengthSquared() > 1.0E-6F) {
            s.netFrame.set(q.normalize());
        }
        storeBody(s, msg.bx, msg.by, msg.bz, msg.bw);
        s.attached = msg.attached;
        s.netEyeOffset = msg.eye;
        s.netLegs = legsOf(msg.legs);
        msg.carrier.store(s);
        Direction axis = Direction.from3DDataValue(msg.axis);
        if (axis != s.boxAxis) {
            s.boxAxis = axis;
            // перестроить хитбокс; сама позиция приходит с сервера
            // rebuild the hitbox; the position itself comes from the server
            p.setPos(p.position());
        }
    }

    /**
     * 31.12: сохранить рамку модели; мусор вместо чисел - модель стоит по рамке камеры.
     * Store the model's frame; garbage instead of numbers - the model follows the camera frame.
     */
    private static void storeBody(ClimbState s, float x, float y, float z, float w) {
        float len = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        if (Float.isFinite(len) && len > 1.0E-3F) {
            s.netBody.set(x / len, y / len, z / len, w / len);
        } else {
            s.netBody.identity();
        }
    }

    /**
     * Скорость ног из байта пакета: не меньше 0 и не больше 2.
     * Leg speed from a packet byte: at least 0 and at most 2.
     */
    private static byte legsOf(byte b) {
        return (byte) Mth.clamp(b, 0, Math.round(2.0F * ClimbState.LEGS_SCALE));
    }

    /**
     * Направление гравитации из байта пакета (повреждённое значение - вниз).
     * Gravity direction from a packet byte (a damaged value - down).
     */
    private static Direction gravityOf(byte b) {
        return b >= 0 && b < 6 ? Direction.from3DDataValue(b) : Direction.DOWN;
    }

    // ------------------------------------------------------------------------------------------
    // отправка
    // senders

    /**
     * Сервер: режим игрока изменился - сообщить ему и всем, кто его видит.
     * Server: a player's mode changed - tell him and everyone who sees him.
     */
    public static void broadcastMode(ServerPlayer sp) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(sp, SyncS2C.of(sp));
    }

    /**
     * Сервер: отправить игроку его собственное состояние целиком (после входа, возрождения, смены измерения).
     * Server: send a player his own whole state (after login, respawn, dimension change).
     */
    public static void sendRestore(ServerPlayer sp) {
        PacketDistributor.sendToPlayer(sp, RestoreS2C.of(sp));
    }

    /**
     * Сервер: отправить одному игроку состояние другого (если тот лазает).
     * Server: send one player the state of another (if that one is climbing).
     */
    public static void sendTo(ServerPlayer receiver, Player target) {
        ClimbState s = ClimbLogic.state(target);
        if (s.active() || !ClimbState.isIdentity(s.frame) || s.boxAxis != Direction.UP) {
            PacketDistributor.sendToPlayer(receiver, SyncS2C.of(target));
        }
    }
}
