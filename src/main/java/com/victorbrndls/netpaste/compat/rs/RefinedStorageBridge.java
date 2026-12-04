package com.victorbrndls.netpaste.compat.rs;

import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.energy.EnergyNetworkComponent;
import com.refinedmods.refinedstorage.api.network.node.GraphNetworkComponent;
import com.refinedmods.refinedstorage.common.api.RefinedStorageApi;
import com.refinedmods.refinedstorage.common.api.security.SecurityHelper;
import com.refinedmods.refinedstorage.common.api.support.network.item.NetworkItemPlayerValidator;
import com.refinedmods.refinedstorage.common.api.support.network.item.NetworkItemTargetBlockEntity;
import com.refinedmods.refinedstorage.common.controller.ControllerBlockEntity;
import com.refinedmods.refinedstorage.common.networking.WirelessTransmitterBlockEntity;
import com.refinedmods.refinedstorage.common.security.BuiltinPermission;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkAccessResult.FailureReason;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;

/**
 * Storage network bridge for Refined Storage networks.
 */
public final class RefinedStorageBridge implements StorageNetworkBridge {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.REFINED_STORAGE;
    }

    @Override
    public boolean canLink(Level level, BlockPos pos, Direction face) {
        return isValidAnchor(level.getBlockEntity(pos));
    }

    @Override
    public NetworkAccessResult resolve(MinecraftServer server, ServerPlayer player, GlobalPos pos) {
        return resolve(server, player, pos, true);
    }

    @Override
    public NetworkAccessResult resolveForMonitoring(MinecraftServer server, ServerPlayer player, GlobalPos pos) {
        return resolve(server, player, pos, false);
    }

    private NetworkAccessResult resolve(
            MinecraftServer server,
            ServerPlayer player,
            GlobalPos pos,
            boolean requireWirelessRange
    ) {
        ServerLevel linkedLevel = server.getLevel(pos.dimension());
        if (linkedLevel == null) {
            return new NetworkAccessResult.Failed(FailureReason.DIMENSION_MISSING);
        }

        if (!linkedLevel.isLoaded(pos.pos())) {
            return new NetworkAccessResult.Failed(FailureReason.CHUNK_UNLOADED);
        }

        BlockEntity be = linkedLevel.getBlockEntity(pos.pos());
        if (!isValidAnchor(be) || !(be instanceof NetworkItemTargetBlockEntity target)) {
            return new NetworkAccessResult.Failed(FailureReason.NODE_MISSING);
        }

        Network network = target.getNetworkForItem();
        if (network == null) {
            return new NetworkAccessResult.Failed(FailureReason.NODE_MISSING);
        }

        if (RefinedStorageApi.INSTANCE.isEnergyRequired()
                && network.getComponent(EnergyNetworkComponent.class).getStored() <= 0) {
            return new NetworkAccessResult.Failed(FailureReason.NETWORK_OFFLINE);
        }

        if (!SecurityHelper.isAllowed(player, BuiltinPermission.EXTRACT, network)) {
            return new NetworkAccessResult.Failed(FailureReason.NO_PERMISSION);
        }

        if (requireWirelessRange && !isPlayerInWirelessRange(network, player)) {
            return new NetworkAccessResult.Failed(FailureReason.OUT_OF_RANGE);
        }

        return new NetworkAccessResult.Connected(new RefinedStorageNetworkHandle(network, pos));
    }

    private static boolean isValidAnchor(@Nullable BlockEntity be) {
        return be instanceof ControllerBlockEntity || be instanceof WirelessTransmitterBlockEntity;
    }

    private static boolean isPlayerInWirelessRange(Network network, ServerPlayer player) {
        NetworkItemPlayerValidator.PlayerCoordinates coordinates = new NetworkItemPlayerValidator.PlayerCoordinates(
                player.level().dimension(),
                player.position()
        );
        return network.getComponent(GraphNetworkComponent.class)
                .getContainers(NetworkItemPlayerValidator.class)
                .stream()
                .anyMatch(validator -> validator.isValid(coordinates));
    }
}
