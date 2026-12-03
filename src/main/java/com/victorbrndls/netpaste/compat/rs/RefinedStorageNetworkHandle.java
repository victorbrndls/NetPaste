package com.victorbrndls.netpaste.compat.rs;

import com.refinedmods.refinedstorage.api.network.Network;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import net.minecraft.core.GlobalPos;

/**
 * Live handle to a Refined Storage network.
 */
public record RefinedStorageNetworkHandle(Network network, GlobalPos anchorPos) implements StorageNetworkHandle {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.REFINED_STORAGE;
    }
}
