package com.victorbrndls.netpaste.compat.ae2;

import appeng.api.networking.IGrid;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import net.minecraft.core.GlobalPos;

/**
 * Live handle to an Applied Energistics 2 ME grid.
 */
public record Ae2NetworkHandle(IGrid grid, GlobalPos anchorPos) implements StorageNetworkHandle {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.AE2;
    }
}
