package com.victorbrndls.netpaste.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Live handle to an Applied Energistics 2 ME grid.
 */
public record Ae2NetworkHandle(IGrid grid, GlobalPos anchorPos) implements StorageNetworkHandle {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.AE2;
    }

    @Override
    public long extractItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR || !grid.getEnergyService().isNetworkPowered()) {
            return 0;
        }
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            return 0;
        }
        Actionable mode = simulate ? Actionable.SIMULATE : Actionable.MODULATE;
        return StorageHelper.poweredExtraction(
                grid.getEnergyService(),
                grid.getStorageService().getInventory(),
                key,
                amount,
                IActionSource.ofPlayer(player),
                mode
        );
    }

    @Override
    public long insertItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR || !grid.getEnergyService().isNetworkPowered()) {
            return 0;
        }
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            return 0;
        }
        Actionable mode = simulate ? Actionable.SIMULATE : Actionable.MODULATE;
        return StorageHelper.poweredInsert(
                grid.getEnergyService(),
                grid.getStorageService().getInventory(),
                key,
                amount,
                IActionSource.ofPlayer(player),
                mode
        );
    }
}
