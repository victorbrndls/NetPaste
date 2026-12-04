package com.victorbrndls.netpaste.storage;

import java.util.List;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Outcome of submitting a calculated autocrafting plan to a storage network.
 */
public sealed interface CraftSubmitOutcome permits
        CraftSubmitOutcome.Started,
        CraftSubmitOutcome.WaitForCapacity,
        CraftSubmitOutcome.Failed {

    record Started(@Nullable Object settleToken, @Nullable Object jobToken) implements CraftSubmitOutcome {}

    /**
     * All suitable CPUs are currently busy; retry once an idle CPU has at least {@code requiredBytes}.
     */
    record WaitForCapacity(long requiredBytes) implements CraftSubmitOutcome {}

    record Failed(CraftFailureReason reason, List<MissingIngredient> missingIngredients)
            implements CraftSubmitOutcome {
        public Failed(CraftFailureReason reason) {
            this(reason, List.of());
        }
    }

    record MissingIngredient(Component name, long amount) {}
}
