package com.catstope.gravityclimb.command;

import com.catstope.gravityclimb.GravityClimb;
import com.catstope.gravityclimb.Settings;
import com.catstope.gravityclimb.climb.ClimbLogic;
import com.catstope.gravityclimb.climb.DebugLog;
import com.catstope.gravityclimb.network.ClimbNetwork;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Команда /climb (переключить), /climb on, /climb off, /climb debug (подробный лог).
 * Кто может включать лазание - все или только операторы - решает настройка climbForEveryone.
 * The /climb command (toggle), /climb on, /climb off, /climb debug (the detailed log). The setting
 * climbForEveryone decides who can turn climbing on: everyone or only operators.
 */
@EventBusSubscriber(modid = GravityClimb.MODID)
public final class ClimbCommand {
    private ClimbCommand() {}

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
        dispatcher.register(Commands.literal("climb")
                .executes(ctx -> set(ctx.getSource(), null))
                .then(Commands.literal("on").executes(ctx -> set(ctx.getSource(), true)))
                .then(Commands.literal("off").executes(ctx -> set(ctx.getSource(), false)))
                .then(Commands.literal("debug").executes(ctx -> debug(ctx.getSource()))));
    }

    /**
     * 27.12: включить/выключить подробный лог (DebugLog).
     * Turn the detailed log on or off (DebugLog).
     */
    private static int debug(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean trusted = trusted(source, player);
        boolean on = DebugLog.toggle(player.getUUID(), trusted);
        ClimbNetwork.sendDebug(player, on);
        source.sendSuccess(() -> Component.translatable(on
                ? "message.gravity_climb_api.debug.on"
                : "message.gravity_climb_api.debug.off"), false);
        return 1;
    }

    /**
     * Оператор или хозяин одиночного мира.
     * An operator or the owner of a singleplayer world.
     */
    static boolean trusted(CommandSourceStack source, ServerPlayer player) {
        return source.hasPermission(2) || source.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    /**
     * Включить/выключить режим (null - переключить), разослать всем и написать сообщение.
     * Turn the mode on or off (null - toggle), send it to everyone and write a message.
     */
    private static int set(CommandSourceStack source, Boolean value) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean enable = value != null ? value : !ClimbLogic.state(player).enabled;
        if (enable && !Settings.climbForEveryone() && !trusted(source, player)) {
            source.sendFailure(Component.translatable("message.gravity_climb_api.only_operators"));
            return 0;
        }
        ClimbLogic.setEnabled(player, enable);
        ClimbNetwork.broadcastMode(player);
        source.sendSuccess(() -> Component.translatable(enable
                ? "message.gravity_climb_api.climb.on"
                : "message.gravity_climb_api.climb.off"), false);
        return 1;
    }
}
