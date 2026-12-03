package com.victorbrndls.netpaste.compat.rs;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;

/**
 * Registers Refined Storage network linking support when Refined Storage is loaded.
 */
public final class RefinedStorageIntegration {
    private RefinedStorageIntegration() {}

    public static void register() {
        StorageNetworkManager.register(new RefinedStorageBridge());
        NetPaste.LOGGER.info("Registered Refined Storage network integration");
    }
}
