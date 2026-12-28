package com.catstope.gravityclimb.command;

import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.GravityLogic;
import com.catstope.gravityclimb.zone.GravityZone;
import com.catstope.gravityclimb.zone.GravityZones;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.Collection;
import java.util.function.UnaryOperator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * /gravity zone - зоны гравитации измерения, в котором введена команда. Смотреть (show, list) могут все,
 * менять - операторы.
 * <ul>
 *   <li>show - включить/выключить показ границ (фиолетовый контур);</li>
 *   <li>list - список;</li>
 *   <li>add &lt;имя&gt; &lt;угол1&gt; &lt;угол2&gt; &lt;направление&gt; [сила] [приоритет];</li>
 *   <li>set &lt;имя&gt; direction|strength|priority &lt;значение&gt;;</li>
 *   <li>remove &lt;имя&gt;.</li>
 * </ul>
 *
 * /gravity zone - gravity zones of the dimension the command is typed in. Everyone may look (show, list), operators may
 * change.
 * <ul>
 *   <li>show - turn the borders on or off (purple outline);</li>
 *   <li>list - the list;</li>
 *   <li>add &lt;name&gt; &lt;corner1&gt; &lt;corner2&gt; &lt;direction&gt; [strength] [priority];</li>
 *   <li>set &lt;name&gt; direction|strength|priority &lt;value&gt;;</li>
 *   <li>remove &lt;name&gt;.</li>
 * </ul>
 */
final class ZoneCommand {
    private ZoneCommand() {}

    private static final String MSG = "message.gravity_climb_api.zone.";

    static LiteralArgumentBuilder<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> zone = Commands.literal("zone");
        zone.then(Commands.literal("show").executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayerOrException();
            boolean shown = !ClimbLogic.state(p).showZones;
            GravityZones.setShown(p, shown);
            int n = GravityZones.of(p.serverLevel()).all().size();
            ctx.getSource().sendSuccess(() -> shown ? Component.translatable(MSG + "shown", n) : Component.translatable(MSG + "hidden"), false);
            return 1;
        }));
        zone.then(Commands.literal("list").executes(ZoneCommand::list));

        RequiredArgumentBuilder<CommandSourceStack, ?> to = Commands.argument("to", BlockPosArgument.blockPos());
        for (Direction d : Direction.values()) {
            to.then(Commands.literal(d.getSerializedName())
                    .executes(ctx -> add(ctx, d, 1.0, 0))
                    .then(strengthArg().executes(ctx -> add(ctx, d, DoubleArgumentType.getDouble(ctx, "strength"), 0))
                            .then(Commands.argument("priority", IntegerArgumentType.integer())
                                    .executes(ctx -> add(ctx, d, DoubleArgumentType.getDouble(ctx, "strength"),
                                            IntegerArgumentType.getInteger(ctx, "priority"))))));
        }
        zone.then(Commands.literal("add").requires(ZoneCommand::mayEdit)
                .then(Commands.argument("name", StringArgumentType.string())
                        .then(Commands.argument("from", BlockPosArgument.blockPos()).then(to))));

        LiteralArgumentBuilder<CommandSourceStack> direction = Commands.literal("direction");
        for (Direction d : Direction.values()) {
            direction.then(Commands.literal(d.getSerializedName()).executes(ctx -> change(ctx, z -> z.withDirection(d))));
        }
        zone.then(Commands.literal("set").requires(ZoneCommand::mayEdit).then(existing()
                .then(direction)
                .then(Commands.literal("strength").then(strengthArg().executes(ctx -> {
                    double value = DoubleArgumentType.getDouble(ctx, "strength");
                    return change(ctx, z -> z.withStrength(value));
                })))
                .then(Commands.literal("priority").then(Commands.argument("priority", IntegerArgumentType.integer()).executes(ctx -> {
                    int value = IntegerArgumentType.getInteger(ctx, "priority");
                    return change(ctx, z -> z.withPriority(value));
                })))));

        zone.then(Commands.literal("remove").requires(ZoneCommand::mayEdit).then(existing().executes(ctx -> {
            String name = StringArgumentType.getString(ctx, "name");
            if (!GravityZones.remove(ctx.getSource().getLevel(), name)) {
                return missing(ctx, name);
            }
            ctx.getSource().sendSuccess(() -> Component.translatable(MSG + "removed", name), true);
            return 1;
        })));
        return zone;
    }

    private static boolean mayEdit(CommandSourceStack src) {
        return src.hasPermission(2);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Double> strengthArg() {
        return Commands.argument("strength", DoubleArgumentType.doubleArg(GravityLogic.MIN_STRENGTH, GravityLogic.MAX_STRENGTH));
    }

    /**
     * Имя существующей зоны с подсказками.
     * The name of an existing zone, with suggestions.
     */
    private static RequiredArgumentBuilder<CommandSourceStack, String> existing() {
        return Commands.argument("name", StringArgumentType.string()).suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                GravityZones.of(ctx.getSource().getLevel()).all().stream().map(z -> StringArgumentType.escapeIfRequired(z.name())), builder));
    }

    private static int add(CommandContext<CommandSourceStack> ctx, Direction d, double strength, int priority) {
        BlockPos from = BlockPosArgument.getBlockPos(ctx, "from"), to = BlockPosArgument.getBlockPos(ctx, "to");
        GravityZone z = GravityZone.ofBlocks(StringArgumentType.getString(ctx, "name"), from, to, d, strength, priority);
        GravityZones.put(ctx.getSource().getLevel(), z, false);
        ctx.getSource().sendSuccess(() -> Component.translatable(MSG + "added", describe(z)), true);
        return 1;
    }

    private static int change(CommandContext<CommandSourceStack> ctx, UnaryOperator<GravityZone> edit) {
        ServerLevel level = ctx.getSource().getLevel();
        String name = StringArgumentType.getString(ctx, "name");
        GravityZone old = GravityZones.of(level).get(name);
        if (old == null) {
            return missing(ctx, name);
        }
        GravityZone z = edit.apply(old);
        GravityZones.replace(level, z);
        ctx.getSource().sendSuccess(() -> Component.translatable(MSG + "changed", describe(z)), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) {
        Collection<GravityZone> all = GravityZones.of(ctx.getSource().getLevel()).all();
        ctx.getSource().sendSuccess(() -> Component.translatable(MSG + "list", all.size()), false);
        for (GravityZone z : all) {
            ctx.getSource().sendSuccess(() -> describe(z), false);
        }
        return all.size();
    }

    private static int missing(CommandContext<CommandSourceStack> ctx, String name) {
        ctx.getSource().sendFailure(Component.translatable(MSG + "missing", name));
        return 0;
    }

    /**
     * «имя: вниз, сила 1.00, приоритет 0, от x y z до x y z».
     * "name: down, strength 1.00, priority 0, from x y z to x y z".
     */
    private static Component describe(GravityZone z) {
        return Component.translatable(MSG + "info", z.name(), GravityCommand.directionName(z.direction()),
                GravityCommand.strength(z.strength()), z.priority(),
                BlockPos.containing(z.box().minX, z.box().minY, z.box().minZ).toShortString(),
                BlockPos.containing(z.box().maxX - 1.0, z.box().maxY - 1.0, z.box().maxZ - 1.0).toShortString());
    }
}
