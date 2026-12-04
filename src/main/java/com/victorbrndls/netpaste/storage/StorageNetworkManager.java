package com.victorbrndls.netpaste.storage;

import com.victorbrndls.netpaste.compat.ae2.Ae2Integration;
import com.victorbrndls.netpaste.compat.rs.RefinedStorageIntegration;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Central registry and dispatch for optional storage network integrations.
 */
public final class StorageNetworkManager {
    private static final Map<NetworkProviderType, StorageNetworkBridge> BRIDGES =
            new EnumMap<>(NetworkProviderType.class);

    private StorageNetworkManager() {}

    public static void init(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            if (ModList.get().isLoaded("ae2")) {
                Ae2Integration.register();
            }
            if (ModList.get().isLoaded("refinedstorage")) {
                RefinedStorageIntegration.register();
            }
        });
    }

    public static synchronized void register(StorageNetworkBridge bridge) {
        BRIDGES.put(bridge.type(), bridge);
    }

    public static synchronized boolean hasAnyProvider() {
        return !BRIDGES.isEmpty();
    }

    public static synchronized Optional<NetworkProviderType> findLinkableProvider(
            Level level,
            BlockPos pos,
            Direction face
    ) {
        for (StorageNetworkBridge bridge : BRIDGES.values()) {
            if (bridge.canLink(level, pos, face)) {
                return Optional.of(bridge.type());
            }
        }
        return Optional.empty();
    }

    public static NetworkAccessResult resolve(ItemStack stack, ServerPlayer player) {
        return resolve(stack.get(ModDataComponents.LINKED_NETWORK), player);
    }

    public static NetworkAccessResult resolve(@Nullable LinkedNetwork linked, ServerPlayer player) {
        return resolve(linked, player, false);
    }

    public static NetworkAccessResult resolveForMonitoring(@Nullable LinkedNetwork linked, ServerPlayer player) {
        return resolve(linked, player, true);
    }

    private static NetworkAccessResult resolve(@Nullable LinkedNetwork linked, ServerPlayer player, boolean forMonitoring) {
        if (linked == null) {
            return new NetworkAccessResult.Failed(NetworkAccessResult.FailureReason.NOT_LINKED);
        }

        StorageNetworkBridge bridge;
        synchronized (StorageNetworkManager.class) {
            bridge = BRIDGES.get(linked.type());
        }
        if (bridge == null) {
            return new NetworkAccessResult.Failed(NetworkAccessResult.FailureReason.MOD_NOT_LOADED);
        }

        MinecraftServer server = player.level().getServer();
        if (server == null) {
            return new NetworkAccessResult.Failed(NetworkAccessResult.FailureReason.DIMENSION_MISSING);
        }

        return forMonitoring
                ? bridge.resolveForMonitoring(server, player, linked.pos())
                : bridge.resolve(server, player, linked.pos());
    }
}
