package com.victorbrndls.netpaste.storage;

import net.minecraft.core.GlobalPos;

/**
 * Validated live handle to a linked storage network.
 */
public interface StorageNetworkHandle {
    NetworkProviderType type();

    GlobalPos anchorPos();
}
