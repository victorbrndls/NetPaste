package com.victorbrndls.netpaste.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * Bridge between NetPaste's mod-agnostic storage layer and a specific storage mod's API.
 */
public interface StorageNetworkBridge {
    NetworkProviderType type();

    boolean canLink(Level level, BlockPos pos, Direction face);

    NetworkAccessResult resolve(MinecraftServer server, ServerPlayer player, GlobalPos pos);

    default NetworkAccessResult resolveForMonitoring(MinecraftServer server, ServerPlayer player, GlobalPos pos) {
        return resolve(server, player, pos);
    }
}
