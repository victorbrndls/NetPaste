package com.victorbrndls.netpaste.compat.ae2;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.security.IActionHost;
import appeng.blockentity.networking.ControllerBlockEntity;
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
import org.jetbrains.annotations.Nullable;

/**
 * Storage network bridge for Applied Energistics 2 ME networks.
 */
public final class Ae2StorageBridge implements StorageNetworkBridge {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.AE2;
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

        if (!linkedLevel.isLoaded(pos.pos()) || !linkedLevel.shouldTickBlocksAt(pos.pos())) {
            return new NetworkAccessResult.Failed(FailureReason.CHUNK_UNLOADED);
        }

        BlockEntity be = linkedLevel.getBlockEntity(pos.pos());
        if (!isValidAnchor(be)) {
            return new NetworkAccessResult.Failed(FailureReason.NODE_MISSING);
        }

        IGridNode node = resolveGridNode(linkedLevel, pos.pos(), be);
        IGrid grid = node != null ? node.getGrid() : null;
        if (grid == null) {
            return new NetworkAccessResult.Failed(FailureReason.NODE_MISSING);
        }

        if (!grid.getEnergyService().isNetworkPowered()) {
            return new NetworkAccessResult.Failed(FailureReason.NETWORK_OFFLINE);
        }

        if (requireWirelessRange && !isPlayerInWirelessRange(grid, player)) {
            return new NetworkAccessResult.Failed(FailureReason.OUT_OF_RANGE);
        }

        return new NetworkAccessResult.Connected(new Ae2NetworkHandle(grid, node, pos));
    }

    private static boolean isValidAnchor(@Nullable BlockEntity be) {
        return be instanceof IWirelessAccessPoint || be instanceof ControllerBlockEntity;
    }

    @Nullable
    private static IGridNode resolveGridNode(ServerLevel level, BlockPos pos, BlockEntity be) {
        if (be instanceof IActionHost actionHost) {
            IGridNode node = actionHost.getActionableNode();
            if (node != null) {
                return node;
            }
        }
        IInWorldGridNodeHost host = GridHelper.getNodeHost(level, pos);
        if (host == null) {
            return null;
        }
        IGridNode node = host.getGridNode(null);
        if (node != null) {
            return node;
        }
        for (Direction direction : Direction.values()) {
            node = host.getGridNode(direction);
            if (node != null) {
                return node;
            }
        }
        return null;
    }

    private static boolean isPlayerInWirelessRange(IGrid grid, ServerPlayer player) {
        for (Class<?> machineClass : grid.getMachineClasses()) {
            if (!IWirelessAccessPoint.class.isAssignableFrom(machineClass)) {
                continue;
            }
            for (Object machine : grid.getMachines(machineClass)) {
                IWirelessAccessPoint wap = (IWirelessAccessPoint) machine;
                if (!wap.isActive()) {
                    continue;
                }
                var location = wap.getLocation();
                if (location.getLevel() != player.level()) {
                    continue;
                }
                BlockPos wapPos = location.getPos();
                double dx = wapPos.getX() - player.getX();
                double dy = wapPos.getY() - player.getY();
                double dz = wapPos.getZ() - player.getZ();
                double range = wap.getRange();
                if (dx * dx + dy * dy + dz * dz < range * range) {
                    return true;
                }
            }
        }
        return false;
    }
}
