package com.victorbrndls.netpaste.storage;

import net.minecraft.server.level.ServerPlayer;

/**
 * An in-flight asynchronous crafting calculation that can be polled and submitted on the server thread.
 */
public interface PendingCraftCalculation {
    boolean isDone();

    void cancel();

    CraftSubmitOutcome submit(StorageNetworkHandle liveHandle, ServerPlayer player);

    static PendingCraftCalculation immediateFailure(CraftFailureReason reason) {
        return new PendingCraftCalculation() {
            @Override
            public boolean isDone() {
                return true;
            }

            @Override
            public void cancel() {}

            @Override
            public CraftSubmitOutcome submit(StorageNetworkHandle liveHandle, ServerPlayer player) {
                return new CraftSubmitOutcome.Failed(reason);
            }
        };
    }
}
