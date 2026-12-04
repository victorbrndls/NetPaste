package com.victorbrndls.netpaste.compat.ae2;

import appeng.api.config.Actionable;
import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.crafting.UnsuitableCpus;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageHelper;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.storage.CraftFailureReason;
import com.victorbrndls.netpaste.storage.CraftJobState;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome.MissingIngredient;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.PendingCraftCalculation;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Live handle to an Applied Energistics 2 ME grid.
 */
public record Ae2NetworkHandle(IGrid grid, IGridNode anchorNode, GlobalPos anchorPos) implements StorageNetworkHandle {
    private static final int MAX_REPORTED_MISSING_INGREDIENTS = 3;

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

    @Override
    public boolean hasAutocraftingPermission(ServerPlayer player) {
        return grid.getEnergyService().isNetworkPowered();
    }

    @Override
    public boolean isCraftable(Item item) {
        if (item == Items.AIR) {
            return false;
        }
        AEItemKey key = AEItemKey.of(item);
        return key != null && grid.getCraftingService().isCraftable(key);
    }

    @Override
    public long getCurrentlyCraftingAmount(Item item) {
        if (item == Items.AIR) {
            return 0;
        }
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            return 0;
        }
        long total = 0;
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            CraftingJobStatus status = cpu.getJobStatus();
            if (status != null && status.crafting().what().equals(key)) {
                total += status.crafting().amount();
            }
        }
        return total;
    }

    @Override
    public List<Object> getActiveJobTokens(Item item) {
        if (item == Items.AIR) {
            return List.of();
        }
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            return List.of();
        }
        List<Object> tokens = new ArrayList<>();
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            CraftingJobStatus status = cpu.getJobStatus();
            if (status != null && status.crafting().what().equals(key)) {
                tokens.add(createTrackedJob(cpu, key, status.crafting().amount()));
            }
        }
        return tokens;
    }

    @Override
    public CraftJobState getCraftJobState(Object jobToken) {
        if (!(jobToken instanceof Ae2TrackedJob tracked)) {
            return CraftJobState.COMPLETED;
        }
        if (tracked.craftId != null) {
            for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
                if (cpu instanceof CraftingCPUCluster cluster) {
                    ICraftingLink link = cluster.craftingLogic.getLastLink();
                    if (link != null && tracked.craftId.equals(link.getCraftingID())) {
                        return CraftJobState.RUNNING;
                    }
                }
            }
            ICraftingLink originalLink = tracked.cpuLink != null ? tracked.cpuLink.get() : null;
            if (originalLink != null && originalLink.isCanceled()) {
                return CraftJobState.CANCELLED;
            }
            return CraftJobState.COMPLETED;
        }

        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            CraftingJobStatus status = cpu.getJobStatus();
            if (status != null && status.crafting().what().equals(tracked.key)) {
                return CraftJobState.RUNNING;
            }
        }
        return CraftJobState.COMPLETED;
    }

    private static Ae2TrackedJob createTrackedJob(ICraftingCPU cpu, AEItemKey key, long amount) {
        if (cpu instanceof CraftingCPUCluster cluster) {
            ICraftingLink link = cluster.craftingLogic.getLastLink();
            if (link != null) {
                return new Ae2TrackedJob(link.getCraftingID(), new WeakReference<>(link), key, amount);
            }
        }
        return new Ae2TrackedJob(null, null, key, amount);
    }

    @Override
    public boolean hasIdleCraftingCapacity(ServerPlayer player, long minBytes) {
        for (ICraftingCPU cpu : grid.getCraftingService().getCpus()) {
            if (!cpu.isBusy()
                    && cpu.getSelectionMode() != CpuSelectionMode.MACHINE_ONLY
                    && cpu.getAvailableStorage() >= minBytes) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean isCraftSettling(Object settleToken) {
        return false;
    }

    @Override
    public PendingCraftCalculation beginCraftCalculation(
            ServerLevel level,
            ServerPlayer player,
            Item item,
            long amount
    ) {
        if (amount <= 0 || item == Items.AIR) {
            return PendingCraftCalculation.immediateFailure(CraftFailureReason.CALCULATION_ERROR);
        }
        if (!grid.getEnergyService().isNetworkPowered()) {
            return PendingCraftCalculation.immediateFailure(CraftFailureReason.NETWORK_UNAVAILABLE);
        }
        AEItemKey key = AEItemKey.of(item);
        if (key == null) {
            return PendingCraftCalculation.immediateFailure(CraftFailureReason.CALCULATION_ERROR);
        }

        IActionSource actionSource = IActionSource.ofPlayer(player);
        // CraftingTreeNode needs a non-null grid node to expand patterns; player sources have no machine host.
        ICraftingSimulationRequester simRequester = new ICraftingSimulationRequester() {
            @Override
            public IActionSource getActionSource() {
                return actionSource;
            }

            @Override
            public IGridNode getGridNode() {
                return anchorNode;
            }
        };

        Future<ICraftingPlan> future = grid.getCraftingService().beginCraftingCalculation(
                level,
                simRequester,
                key,
                amount,
                CalculationStrategy.REPORT_MISSING_ITEMS
        );
        return new Ae2PendingCraftCalculation(key, future);
    }

    private static List<MissingIngredient> extractMissingIngredients(KeyCounter missingItems) {
        List<Object2LongMap.Entry<AEKey>> entries = new ArrayList<>();
        for (Object2LongMap.Entry<AEKey> entry : missingItems) {
            if (entry.getLongValue() > 0) {
                entries.add(entry);
            }
        }
        entries.sort(Comparator.comparingLong((Object2LongMap.Entry<AEKey> e) -> e.getLongValue()).reversed());

        int count = Math.min(entries.size(), MAX_REPORTED_MISSING_INGREDIENTS);
        List<MissingIngredient> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Object2LongMap.Entry<AEKey> entry = entries.get(i);
            result.add(new MissingIngredient(entry.getKey().getDisplayName(), entry.getLongValue()));
        }
        return result;
    }

    private static final class Ae2TrackedJob {
        @Nullable
        private final UUID craftId;
        @Nullable
        private final WeakReference<ICraftingLink> cpuLink;
        private final AEItemKey key;
        private final long amount;

        private Ae2TrackedJob(
                @Nullable UUID craftId,
                @Nullable WeakReference<ICraftingLink> cpuLink,
                AEItemKey key,
                long amount
        ) {
            this.craftId = craftId;
            this.cpuLink = cpuLink;
            this.key = key;
            this.amount = amount;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof Ae2TrackedJob other)) {
                return false;
            }
            return craftId != null && other.craftId != null && craftId.equals(other.craftId);
        }

        @Override
        public int hashCode() {
            return craftId != null ? Objects.hashCode(craftId) : System.identityHashCode(this);
        }
    }

    private static final class Ae2PendingCraftCalculation implements PendingCraftCalculation {
        private final AEItemKey key;
        private final Future<ICraftingPlan> future;

        private Ae2PendingCraftCalculation(AEItemKey key, Future<ICraftingPlan> future) {
            this.key = key;
            this.future = future;
        }

        @Override
        public boolean isDone() {
            return future.isDone();
        }

        @Override
        public void cancel() {
            future.cancel(true);
        }

        @Override
        public CraftSubmitOutcome submit(StorageNetworkHandle liveHandle, ServerPlayer player) {
            if (!(liveHandle instanceof Ae2NetworkHandle liveAe2)
                    || !liveAe2.grid().getEnergyService().isNetworkPowered()) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.NETWORK_UNAVAILABLE);
            }

            ICraftingPlan plan;
            try {
                plan = future.get();
            } catch (CancellationException e) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_TIMEOUT);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_ERROR);
            } catch (ExecutionException e) {
                NetPaste.LOGGER.warn("AE2 crafting calculation failed", e.getCause());
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_ERROR);
            }

            if (plan.simulation()) {
                return new CraftSubmitOutcome.Failed(
                        CraftFailureReason.MISSING_INGREDIENTS,
                        extractMissingIngredients(plan.missingItems())
                );
            }

            Set<ICraftingCPU> idleBefore = Collections.newSetFromMap(new IdentityHashMap<>());
            for (ICraftingCPU cpu : liveAe2.grid().getCraftingService().getCpus()) {
                if (!cpu.isBusy()) {
                    idleBefore.add(cpu);
                }
            }

            ICraftingSubmitResult result = liveAe2.grid().getCraftingService().submitJob(
                    plan,
                    null,
                    null,
                    true,
                    IActionSource.ofPlayer(player)
            );
            if (result.successful()) {
                ICraftingCPU assignedCpu = findAssignedCpu(liveAe2, idleBefore, key);
                Ae2TrackedJob trackedJob = assignedCpu != null
                        ? createTrackedJob(assignedCpu, key, plan.finalOutput().amount())
                        : new Ae2TrackedJob(null, null, key, plan.finalOutput().amount());
                return new CraftSubmitOutcome.Started(null, trackedJob);
            }

            CraftingSubmitErrorCode errorCode = result.errorCode();
            if (errorCode == null) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_ERROR);
            }

            return switch (errorCode) {
                case NO_CPU_FOUND -> new CraftSubmitOutcome.Failed(CraftFailureReason.NO_CPU);
                case CPU_BUSY -> new CraftSubmitOutcome.WaitForCapacity(plan.bytes());
                case NO_SUITABLE_CPU_FOUND -> mapUnsuitableCpus(result.errorDetail(), plan.bytes());
                case CPU_TOO_SMALL -> new CraftSubmitOutcome.Failed(CraftFailureReason.CPU_TOO_SMALL);
                case CPU_OFFLINE -> new CraftSubmitOutcome.Failed(CraftFailureReason.CPU_OFFLINE);
                case MISSING_INGREDIENT -> {
                    if (result.errorDetail() instanceof GenericStack missing) {
                        yield new CraftSubmitOutcome.Failed(
                                CraftFailureReason.MISSING_INGREDIENTS,
                                List.of(new MissingIngredient(missing.what().getDisplayName(), missing.amount()))
                        );
                    }
                    yield new CraftSubmitOutcome.Failed(CraftFailureReason.MISSING_INGREDIENTS);
                }
                case INCOMPLETE_PLAN -> new CraftSubmitOutcome.Failed(CraftFailureReason.MISSING_INGREDIENTS);
            };
        }

        @Nullable
        private static ICraftingCPU findAssignedCpu(
                Ae2NetworkHandle liveAe2,
                Set<ICraftingCPU> idleBefore,
                AEItemKey key
        ) {
            ICraftingCPU fallback = null;
            for (ICraftingCPU cpu : liveAe2.grid().getCraftingService().getCpus()) {
                if (idleBefore.contains(cpu) && cpu.isBusy()) {
                    CraftingJobStatus status = cpu.getJobStatus();
                    if (status != null && status.crafting().what().equals(key)) {
                        return cpu;
                    }
                    if (fallback == null) {
                        fallback = cpu;
                    }
                }
            }
            return fallback;
        }

        private static CraftSubmitOutcome mapUnsuitableCpus(Object errorDetail, long requiredBytes) {
            if (errorDetail instanceof UnsuitableCpus unsuitable) {
                if (unsuitable.busy() > 0) {
                    return new CraftSubmitOutcome.WaitForCapacity(requiredBytes);
                }
                if (unsuitable.tooSmall() > 0) {
                    return new CraftSubmitOutcome.Failed(CraftFailureReason.CPU_TOO_SMALL);
                }
                if (unsuitable.offline() > 0) {
                    return new CraftSubmitOutcome.Failed(CraftFailureReason.CPU_OFFLINE);
                }
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CPU_EXCLUDED);
            }
            return new CraftSubmitOutcome.WaitForCapacity(requiredBytes);
        }
    }
}
