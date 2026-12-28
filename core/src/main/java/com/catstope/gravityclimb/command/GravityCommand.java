package com.catstope.gravityclimb.command;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.Settings;
import com.catstope.gravityclimb.api.GravityClimbAPI;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.zone.GravityField;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Команда /gravity. Без цели действует на того, кто вводит (менять могут все или только
 * операторы - настройка gravityForEveryone, смотреть могут все);
 * с целью (ник, @a, @e[...], UUID сущности) - нужны права оператора, как у ванильных команд.
 * <ul>
 *   <li>/gravity [get &lt;цель&gt;] - показать направление и силу;</li>
 *   <li>/gravity set direction &lt;down|up|north|south|east|west&gt; [цель] - только направление;</li>
 *   <li>/gravity set strength &lt;0..10&gt; [цель] - только сила (1 обычная, 0.38 Марс, 0.165 Луна, 2.5 Юпитер);</li>
 *   <li>/gravity set &lt;направление&gt; &lt;сила&gt; [цель] - сразу оба;</li>
 *   <li>/gravity rotate &lt;left|right|forward|back|flip&gt; [цель] - повернуть относительно взгляда (у каждой цели - её взгляд);</li>
 *   <li>/gravity reset [direction|strength] [цель] - вернуть обычное (вниз, сила 1) целиком или что-то одно.</li>
 *   <li>/gravity zone ... - зоны гравитации (ZoneCommand).</li>
 * </ul>
 * 25.12: цели - игроки и сущности (предметы, стрелы, динамит, вагонетки...). Летающие и водные мобы и боссы пока пропускаются (с сообщением).
 * У сущности из rotate работает только flip: «своего взгляда» у предмета нет.
 *
 * The /gravity command. Without a target it acts on the one who types it (the setting gravityForEveryone decides
 * who can change it: everyone or only operators; everyone can look); with a target (name, @a, @e[...], entity UUID) operator rights are needed, as for vanilla commands.
 * <ul>
 *   <li>/gravity [get &lt;target&gt;] - show the direction and the strength;</li>
 *   <li>/gravity set direction ... [target] - only the direction;</li>
 *   <li>/gravity set strength &lt;0..10&gt; [target] - only the strength (1 normal, 0.38 Mars, 0.165 Moon, 2.5
 * Jupiter);</li>
 *   <li>/gravity set &lt;direction&gt; &lt;strength&gt; [target] - both at once;</li>
 *   <li>/gravity rotate ... [target] - turn relative to the look (each target has its own look);</li>
 *   <li>/gravity reset [direction|strength] [target] - back to normal (down, strength 1), all or one of the two.</li>
 *   <li>/gravity zone ... - gravity zones (ZoneCommand).</li>
 * </ul>
 * Targets are players and entities (items, arrows, TNT, minecarts...). Flying and water mobs and bosses are skipped for now
 * (with a message). For an entity only flip of the rotate words works: an item has no look of its own.
 */
@EventBusSubscriber(modid = GravityClimb.MODID)
public final class GravityCommand {
    private GravityCommand() {}

    /**
     * Слова «относительно взгляда».
     * Words "relative to the look".
     */
    private static final String[] RELATIVE = {"left", "right", "forward", "back", "flip"};
    /**
     * Права для команд с целью (как у /gamemode, /tp).
     * Rights for commands with a target (as for /gamemode, /tp).
     */
    private static final int OP_LEVEL = 2;

    /**
     * Что сделать с одним игроком и с одной сущностью (null - с сущностями так нельзя); возвращает сообщение об этом.
     * What to do with one player and with one entity (null - impossible for entities); returns a message about it.
     */
    private record Action(java.util.function.Function<ServerPlayer, Component> player,
                          java.util.function.Function<Entity, Component> entity) {
        Component apply(Entity e) {
            if (e instanceof ServerPlayer p) {
                return player.apply(p);
            }
            return entity != null && GravityClimbAPI.supportsGravity(e) ? entity.apply(e) : null;
        }
    }

    /**
     * Регистрация команды при запуске сервера/мира.
     * Registers the command when a server or world starts.
     */
    @SubscribeEvent
    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    /**
     * Описание синтаксиса команды.
     * Describes the command syntax.
     */
    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("gravity")
                .executes(ctx -> runSelf(ctx, INFO));

        // /gravity get [цель]
        // /gravity get [target]
        root.then(withTargets(Commands.literal("get"), ctx -> INFO));

        // /gravity set ...
        LiteralArgumentBuilder<CommandSourceStack> set = Commands.literal("set");
        LiteralArgumentBuilder<CommandSourceStack> setDirection = Commands.literal("direction");
        for (Direction d : Direction.values()) {
            setDirection.then(withTargets(Commands.literal(d.getSerializedName()), ctx -> new Action(p -> setDirection(p, d), e -> setEntity(e, d, null))));
        }
        set.then(setDirection);
        set.then(Commands.literal("strength").then(withTargets(
                Commands.argument("value", DoubleArgumentType.doubleArg(GravityLogic.MIN_STRENGTH, GravityLogic.MAX_STRENGTH)),
                ctx -> {
                    double value = DoubleArgumentType.getDouble(ctx, "value");
                    return new Action(p -> setStrength(p, value), e -> setEntity(e, null, value));
                })));
        for (Direction d : Direction.values()) {
            set.then(Commands.literal(d.getSerializedName()).then(withTargets(
                    Commands.argument("value", DoubleArgumentType.doubleArg(GravityLogic.MIN_STRENGTH, GravityLogic.MAX_STRENGTH)),
                    ctx -> {
                        double value = DoubleArgumentType.getDouble(ctx, "value");
                        return new Action(p -> setBoth(p, d, value), e -> setEntity(e, d, value));
                    })));
        }
        root.then(set);

        // /gravity rotate <слово> [цель]
        // /gravity rotate <word> [target]
        LiteralArgumentBuilder<CommandSourceStack> rotate = Commands.literal("rotate");
        for (String word : RELATIVE) {
            rotate.then(withTargets(Commands.literal(word), ctx -> new Action(p -> rotate(p, word),
                    word.equals("flip") ? e -> setEntity(e, ownOf(e).direction().getOpposite(), null) : null)));
        }
        root.then(rotate);

        // /gravity reset [direction|strength] [цель]
        // /gravity reset [direction|strength] [target]
        LiteralArgumentBuilder<CommandSourceStack> reset = Commands.literal("reset");
        reset.then(withTargets(Commands.literal("direction"), ctx -> new Action(GravityCommand::resetDirection, e -> setEntity(e, Direction.DOWN, null))));
        reset.then(withTargets(Commands.literal("strength"), ctx -> new Action(GravityCommand::resetStrength, e -> setEntity(e, null, 1.0))));
        root.then(withTargets(reset, ctx -> new Action(GravityCommand::resetAll, e -> setEntity(e, Direction.DOWN, 1.0))));

        root.then(ZoneCommand.build());
        dispatcher.register(root);
    }

    /**
     * Достаёт из контекста команды, что делать (значения аргументов читаются в момент выполнения).
     * Gets from the command context what to do (argument values are read at the moment of execution).
     */
    @FunctionalInterface
    private interface ActionFactory {
        Action make(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException;
    }

    /**
     * Узел команды: без цели - на себя, с аргументом «targets» (нужны права оператора) - на цели.
     * A command node: without a target - on oneself, with the "targets" argument (operator rights needed) - on the targets.
     */
    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T withTargets(T node, ActionFactory factory) {
        node.executes(ctx -> runSelf(ctx, factory.make(ctx)));
        node.then(Commands.argument("targets", EntityArgument.entities())
                .requires(src -> src.hasPermission(OP_LEVEL))
                .executes(ctx -> runTargets(ctx, EntityArgument.getEntities(ctx, "targets"), factory.make(ctx))));
        return node;
    }

    /**
     * Выполнить на том, кто ввёл команду.
     * Run on the player who typed the command.
     */
    private static int runSelf(CommandContext<CommandSourceStack> ctx, Action action) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (action != INFO && !Settings.gravityForEveryone() && !ClimbCommand.trusted(ctx.getSource(), player)) {
            ctx.getSource().sendFailure(Component.translatable("message.gravity_climb_api.only_operators"));
            return 0;
        }
        Component msg = action.apply(player);
        ctx.getSource().sendSuccess(() -> msg, false);
        return 1;
    }

    /**
     * Выполнить на целях: игроки и сущности меняются, летающие и водные мобы и боссы пока пропускаются.
     * Run on the targets: players and entities are changed, flying and water mobs and bosses are skipped for now.
     */
    private static int runTargets(CommandContext<CommandSourceStack> ctx, Collection<? extends Entity> targets, Action action) {
        CommandSourceStack source = ctx.getSource();
        List<Component> done = new ArrayList<>();
        for (Entity e : targets) {
            Component msg = action.apply(e);
            if (msg != null) {
                done.add(msg);
            }
        }
        int skipped = targets.size() - done.size();
        if (skipped > 0) {
            source.sendFailure(Component.translatable("message.gravity_climb_api.gravity.skipped", skipped));
        }
        if (done.size() <= 3) {
            for (Component msg : done) {
                source.sendSuccess(() -> msg, true);
            }
        } else {
            int n = done.size();
            source.sendSuccess(() -> Component.translatable("message.gravity_climb_api.gravity.many", n), true);
        }
        return done.size();
    }

    // ------------------------------------------------------------------------------------------
    // действия над одной сущностью (не игроком)
    // actions on one entity (not a player)

    private static final Action INFO = new Action(GravityCommand::info, GravityCommand::entityInfo);

    private static GravityField.Pull ownOf(Entity e) {
        GravityField.Pull own = GravityField.own(e);
        return own == null ? new GravityField.Pull(Direction.DOWN, 1.0) : own;
    }

    /**
     * Сменить свою гравитацию сущности; null - это оставить как было.
     * Change an entity's own gravity; null - leave this part as it was.
     */
    private static Component setEntity(Entity e, Direction direction, Double strength) {
        GravityField.Pull old = ownOf(e);
        GravityClimbAPI.setEntityGravity(e, direction != null ? direction : old.direction(), strength != null ? strength : old.strength());
        return entityInfo(e);
    }

    private static Component entityInfo(Entity e) {
        GravityField.Pull own = ownOf(e);
        return Component.translatable("message.gravity_climb_api.gravity.info", e.getDisplayName(), directionName(own.direction()),
                strength(own.strength()));
    }

    // ------------------------------------------------------------------------------------------
    // действия над одним игроком
    // actions on one player

    private static Component info(ServerPlayer p) {
        return Component.translatable("message.gravity_climb_api.gravity.info", p.getDisplayName(),
                directionName(GravityClimbAPI.getGravity(p)), strength(GravityClimbAPI.getGravityStrength(p))).append(zoneNote(p));
    }

    /**
     * В зоне: её имя и своя гравитация, которая вернётся на выходе.
     * In a zone: its name and the own gravity that will return on leaving.
     */
    private static Component zoneNote(ServerPlayer p) {
        String zone = GravityClimbAPI.getZone(p);
        return zone == null ? Component.empty() : Component.translatable("message.gravity_climb_api.zone.inside", zone,
                directionName(GravityLogic.ownGravity(p)), strength(GravityLogic.ownStrength(p)));
    }

    private static Component setDirection(ServerPlayer p, Direction d) {
        GravityClimbAPI.setGravity(p, d);
        return Component.translatable("message.gravity_climb_api.gravity.set", p.getDisplayName(), directionName(d)).append(zoneNote(p));
    }

    private static Component setStrength(ServerPlayer p, double value) {
        GravityClimbAPI.setGravityStrength(p, value);
        return Component.translatable("message.gravity_climb_api.gravity.strength", p.getDisplayName(),
                strength(GravityLogic.ownStrength(p))).append(zoneNote(p));
    }

    private static Component setBoth(ServerPlayer p, Direction d, double value) {
        GravityClimbAPI.setGravity(p, d);
        GravityClimbAPI.setGravityStrength(p, value);
        return info(p);
    }

    private static Component rotate(ServerPlayer p, String word) {
        Direction d = GravityLogic.relative(p, word);
        return d == null ? info(p) : setDirection(p, d);
    }

    private static Component resetAll(ServerPlayer p) {
        GravityClimbAPI.resetGravity(p);
        GravityClimbAPI.setGravityStrength(p, 1.0);
        return Component.translatable("message.gravity_climb_api.gravity.reset", p.getDisplayName());
    }

    private static Component resetDirection(ServerPlayer p) {
        GravityClimbAPI.resetGravity(p);
        return setDirection(p, Direction.DOWN);
    }

    private static Component resetStrength(ServerPlayer p) {
        return setStrength(p, 1.0);
    }

    /**
     * Переводимое название направления.
     * Translatable name of a direction.
     */
    static Component directionName(Direction d) {
        return Component.translatable("message.gravity_climb_api.direction." + d.getSerializedName());
    }

    /**
     * Сила для сообщения: 2 знака после точки.
     * Strength for a message: 2 digits after the point.
     */
    static String strength(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }
}
