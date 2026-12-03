package com.victorbrndls.netpaste.command;

import com.victorbrndls.netpaste.paste.AutocraftQueueManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Registers server commands for managing NetPaste state.
 */
public final class NetPasteCommands {
    private NetPasteCommands() {}

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("netpaste")
                        .then(Commands.literal("cancel")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    int cancelled = AutocraftQueueManager.cancelPlayerQueues(player.getUUID());
                                    if (cancelled > 0) {
                                        ctx.getSource().sendSuccess(
                                                () -> Component.translatable(
                                                        "message.netpaste.autocraft.command_cancelled",
                                                        cancelled
                                                ).withStyle(ChatFormatting.YELLOW),
                                                false
                                        );
                                    } else {
                                        ctx.getSource().sendSuccess(
                                                () -> Component.translatable(
                                                        "message.netpaste.autocraft.command_none"
                                                ).withStyle(ChatFormatting.GRAY),
                                                false
                                        );
                                    }
                                    return cancelled;
                                }))
        );
    }
}
