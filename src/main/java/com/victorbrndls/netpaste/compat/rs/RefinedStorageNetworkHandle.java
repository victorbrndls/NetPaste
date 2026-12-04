package com.victorbrndls.netpaste.compat.rs;

import com.refinedmods.refinedstorage.api.autocrafting.preview.Preview;
import com.refinedmods.refinedstorage.api.autocrafting.preview.PreviewItem;
import com.refinedmods.refinedstorage.api.autocrafting.status.TaskStatus;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskId;
import com.refinedmods.refinedstorage.api.autocrafting.task.TaskState;
import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.autocrafting.AutocraftingNetworkComponent;
import com.refinedmods.refinedstorage.api.network.energy.EnergyNetworkComponent;
import com.refinedmods.refinedstorage.api.network.impl.autocrafting.TimeoutableCancellationToken;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.api.resource.ResourceKey;
import com.refinedmods.refinedstorage.common.api.RefinedStorageApi;
import com.refinedmods.refinedstorage.common.api.security.SecurityHelper;
import com.refinedmods.refinedstorage.common.api.storage.PlayerActor;
import com.refinedmods.refinedstorage.common.security.BuiltinPermission;
import com.refinedmods.refinedstorage.common.support.resource.FluidResource;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;
import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.storage.CraftFailureReason;
import com.victorbrndls.netpaste.storage.CraftJobState;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome.MissingIngredient;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.PendingCraftCalculation;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Live handle to a Refined Storage network.
 */
public record RefinedStorageNetworkHandle(Network network, GlobalPos anchorPos) implements StorageNetworkHandle {
    private static final int MAX_REPORTED_MISSING_INGREDIENTS = 3;

    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.REFINED_STORAGE;
    }

    @Override
    public long extractItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR || !isPowered()) {
            return 0;
        }
        StorageNetworkComponent storage = network.getComponent(StorageNetworkComponent.class);
        return storage.extract(
                new ItemResource(item),
                amount,
                simulate ? Action.SIMULATE : Action.EXECUTE,
                new PlayerActor(player)
        );
    }

    @Override
    public long insertItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR) {
            return 0;
        }
        StorageNetworkComponent storage = network.getComponent(StorageNetworkComponent.class);
        return storage.insert(
                new ItemResource(item),
                amount,
                simulate ? Action.SIMULATE : Action.EXECUTE,
                new PlayerActor(player)
        );
    }

    @Override
    public boolean hasAutocraftingPermission(ServerPlayer player) {
        return isPowered() && SecurityHelper.isAllowed(player, BuiltinPermission.AUTOCRAFTING, network);
    }

    @Override
    public boolean isCraftable(Item item) {
        if (item == Items.AIR) {
            return false;
        }
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        return !autocrafting.getPatternsByOutput(new ItemResource(item)).isEmpty();
    }

    @Override
    public long getCurrentlyCraftingAmount(Item item) {
        if (item == Items.AIR) {
            return 0;
        }
        ItemResource target = new ItemResource(item);
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        long total = 0;
        for (TaskStatus status : autocrafting.getStatuses()) {
            if (status.state() != TaskState.COMPLETED && status.info().resource().equals(target)) {
                total += status.info().amount();
            }
        }
        return total;
    }

    @Override
    public List<Object> getActiveJobTokens(Item item) {
        if (item == Items.AIR) {
            return List.of();
        }
        ItemResource target = new ItemResource(item);
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        List<Object> tokens = new ArrayList<>();
        for (TaskStatus status : autocrafting.getStatuses()) {
            if (status.state() != TaskState.COMPLETED && status.info().resource().equals(target)) {
                tokens.add(status.info().id());
            }
        }
        return tokens;
    }

    @Override
    public CraftJobState getCraftJobState(Object jobToken) {
        if (!(jobToken instanceof TaskId taskId)) {
            return CraftJobState.COMPLETED;
        }
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        for (TaskStatus status : autocrafting.getStatuses()) {
            if (status.info().id().equals(taskId)) {
                return status.state() == TaskState.COMPLETED ? CraftJobState.COMPLETED : CraftJobState.RUNNING;
            }
        }
        return CraftJobState.COMPLETED;
    }

    @Override
    public boolean hasIdleCraftingCapacity(ServerPlayer player, long minBytes) {
        return true;
    }

    @Override
    public boolean isCraftSettling(Object settleToken) {
        if (!(settleToken instanceof TaskId taskId)) {
            return false;
        }
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        for (TaskStatus status : autocrafting.getStatuses()) {
            if (status.info().id().equals(taskId)) {
                return status.state() == TaskState.READY;
            }
        }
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
        if (!isPowered()) {
            return PendingCraftCalculation.immediateFailure(CraftFailureReason.NETWORK_UNAVAILABLE);
        }
        if (!SecurityHelper.isAllowed(player, BuiltinPermission.AUTOCRAFTING, network)) {
            return PendingCraftCalculation.immediateFailure(CraftFailureReason.NO_PERMISSION);
        }

        ItemResource resource = new ItemResource(item);
        TimeoutableCancellationToken token = new TimeoutableCancellationToken();
        AutocraftingNetworkComponent autocrafting = network.getComponent(AutocraftingNetworkComponent.class);
        CompletableFuture<Optional<Preview>> future = autocrafting.getPreview(resource, amount, token);
        return new RsPendingCraftCalculation(resource, amount, token, future);
    }

    private boolean isPowered() {
        return !RefinedStorageApi.INSTANCE.isEnergyRequired()
                || network.getComponent(EnergyNetworkComponent.class).getStored() > 0;
    }

    private static List<MissingIngredient> extractMissingIngredients(List<PreviewItem> items) {
        List<PreviewItem> missing = new ArrayList<>();
        for (PreviewItem item : items) {
            if (item.missing() > 0) {
                missing.add(item);
            }
        }
        missing.sort(Comparator.comparingLong(PreviewItem::missing).reversed());

        int count = Math.min(missing.size(), MAX_REPORTED_MISSING_INGREDIENTS);
        List<MissingIngredient> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            PreviewItem entry = missing.get(i);
            result.add(new MissingIngredient(formatResourceName(entry.resource()), entry.missing()));
        }
        return result;
    }

    private static Component formatResourceName(ResourceKey resource) {
        if (resource instanceof ItemResource itemResource) {
            return itemResource.toItemStack().getHoverName();
        }
        if (resource instanceof FluidResource fluidResource) {
            return fluidResource.fluid().getFluidType().getDescription();
        }
        return Component.literal(resource.toString());
    }

    private static final class RsPendingCraftCalculation implements PendingCraftCalculation {
        private final ItemResource resource;
        private final long amount;
        private final TimeoutableCancellationToken token;
        private final CompletableFuture<Optional<Preview>> future;

        private RsPendingCraftCalculation(
                ItemResource resource,
                long amount,
                TimeoutableCancellationToken token,
                CompletableFuture<Optional<Preview>> future
        ) {
            this.resource = resource;
            this.amount = amount;
            this.token = token;
            this.future = future;
        }

        @Override
        public boolean isDone() {
            return future.isDone();
        }

        @Override
        public void cancel() {
            token.cancel();
            future.cancel(true);
        }

        @Override
        public CraftSubmitOutcome submit(StorageNetworkHandle liveHandle, ServerPlayer player) {
            if (!(liveHandle instanceof RefinedStorageNetworkHandle liveRs) || !liveRs.isPowered()) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.NETWORK_UNAVAILABLE);
            }
            if (!SecurityHelper.isAllowed(player, BuiltinPermission.AUTOCRAFTING, liveRs.network())) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.NO_PERMISSION);
            }

            Optional<Preview> previewOpt;
            try {
                previewOpt = future.get();
            } catch (CancellationException e) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_TIMEOUT);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_ERROR);
            } catch (ExecutionException e) {
                NetPaste.LOGGER.warn("Refined Storage autocrafting preview failed", e.getCause());
                return new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_ERROR);
            }

            if (previewOpt.isEmpty()) {
                return new CraftSubmitOutcome.Failed(CraftFailureReason.NETWORK_UNAVAILABLE);
            }

            Preview preview = previewOpt.get();
            return switch (preview.type()) {
                case MISSING_RESOURCES -> new CraftSubmitOutcome.Failed(
                        CraftFailureReason.MISSING_INGREDIENTS,
                        extractMissingIngredients(preview.items())
                );
                case CYCLE_DETECTED -> new CraftSubmitOutcome.Failed(CraftFailureReason.PATTERN_CYCLE);
                case OVERFLOW -> new CraftSubmitOutcome.Failed(CraftFailureReason.OVERFLOW);
                case CANCELLED -> new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_TIMEOUT);
                case NOT_AVAILABLE -> new CraftSubmitOutcome.Failed(CraftFailureReason.NETWORK_UNAVAILABLE);
                case SUCCESS -> {
                    AutocraftingNetworkComponent autocrafting =
                            liveRs.network().getComponent(AutocraftingNetworkComponent.class);
                    Optional<TaskId> taskId = autocrafting.startTask(
                            resource,
                            amount,
                            new PlayerActor(player),
                            false,
                            new TimeoutableCancellationToken()
                    );
                    if (taskId.isPresent()) {
                        // Wait until TaskImpl extracts its initial ingredients on the autocrafter's next tick.
                        yield new CraftSubmitOutcome.Started(taskId.get(), taskId.get());
                    }
                    yield new CraftSubmitOutcome.Failed(CraftFailureReason.MISSING_INGREDIENTS);
                }
            };
        }
    }
}
