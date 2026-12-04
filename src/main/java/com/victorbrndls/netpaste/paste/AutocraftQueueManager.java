package com.victorbrndls.netpaste.paste;

import com.victorbrndls.netpaste.network.CraftCompleteNotificationPayload;
import com.victorbrndls.netpaste.paste.StructurePaster.MissingItem;
import com.victorbrndls.netpaste.storage.CraftFailureReason;
import com.victorbrndls.netpaste.storage.CraftJobState;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome;
import com.victorbrndls.netpaste.storage.CraftSubmitOutcome.MissingIngredient;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkAccessResult.FailureReason;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.PendingCraftCalculation;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Coordinates sequential autocrafting calculations and AE2 CPU overflow queues per player and linked network.
 */
public final class AutocraftQueueManager {
    private static final int MAX_CALCULATION_TICKS = 200;
    private static final int MAX_SETTLE_TICKS = 5;
    private static final int OVERFLOW_POLL_INTERVAL_TICKS = 20;
    private static final int WATCH_POLL_INTERVAL_TICKS = 20;
    private static final int MAX_UNAVAILABLE_WATCH_TICKS = 20 * 60 * 10;
    private static final int MAX_WATCH_TICKS = 20 * 60 * 30;
    private static final int MAX_CHAT_ITEMS = 8;
    private static final int MAX_INLINE_ITEMS = 4;

    private static final Map<QueueKey, NetworkCraftQueue> QUEUES = new LinkedHashMap<>();

    public record CancelResult(int cancelledPending, int stoppedWatching) {
        public boolean any() {
            return cancelledPending > 0 || stoppedWatching > 0;
        }
    }

    private AutocraftQueueManager() {}

    public static void onServerTick(ServerTickEvent.Post event) {
        if (QUEUES.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        Iterator<Map.Entry<QueueKey, NetworkCraftQueue>> iterator = QUEUES.entrySet().iterator();
        while (iterator.hasNext()) {
            NetworkCraftQueue queue = iterator.next().getValue();
            if (queue.tick(server)) {
                iterator.remove();
            }
        }
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        cancelPlayerQueues(event.getEntity().getUUID());
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        for (NetworkCraftQueue queue : QUEUES.values()) {
            queue.cancelAll();
        }
        QUEUES.clear();
    }

    public static long getPendingQueuedAmount(LinkedNetwork network, Item item) {
        long total = 0;
        for (Map.Entry<QueueKey, NetworkCraftQueue> entry : QUEUES.entrySet()) {
            if (entry.getKey().network().equals(network)) {
                total += entry.getValue().getPendingAmount(item);
            }
        }
        return total;
    }

    public static CancelResult cancelPlayerQueues(UUID playerId) {
        int cancelledPending = 0;
        int stoppedWatching = 0;
        Iterator<Map.Entry<QueueKey, NetworkCraftQueue>> iterator = QUEUES.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<QueueKey, NetworkCraftQueue> entry = iterator.next();
            if (entry.getKey().playerId().equals(playerId)) {
                NetworkCraftQueue queue = entry.getValue();
                stoppedWatching += queue.getTrackedJobCount();
                cancelledPending += queue.cancelAll();
                iterator.remove();
            }
        }
        return new CancelResult(cancelledPending, stoppedWatching);
    }

    public static void clearCompletionWatch(UUID playerId, LinkedNetwork network) {
        QueueKey key = new QueueKey(playerId, network);
        NetworkCraftQueue queue = QUEUES.get(key);
        if (queue == null) {
            return;
        }
        queue.clearWatchState();
        if (queue.isWatchOnlyIdle()) {
            QUEUES.remove(key);
        }
    }

    public static void clearPassiveWatches(UUID playerId) {
        Iterator<Map.Entry<QueueKey, NetworkCraftQueue>> iterator = QUEUES.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<QueueKey, NetworkCraftQueue> entry = iterator.next();
            if (entry.getKey().playerId().equals(playerId) && entry.getValue().isWatchOnly()) {
                entry.getValue().clearWatchState();
                iterator.remove();
            }
        }
    }

    public static void handleMissingMaterials(
            ServerLevel level,
            ServerPlayer player,
            LinkedNetwork linkedNetwork,
            StorageNetworkHandle handle,
            Map<Item, Integer> requiredItems,
            List<MissingItem> missingItems
    ) {
        List<MissingItem> sorted = new ArrayList<>(missingItems);
        sorted.sort(Comparator
                .comparingInt(MissingItem::missing)
                .reversed()
                .thenComparing(entry -> entry.item().getDefaultInstance().getHoverName().getString()));

        if (!handle.hasAutocraftingPermission(player)) {
            StructurePaster.reportMissingMaterials(player, sorted, null);
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.autocraft.no_permission",
                    handle.type().displayName()
            ).withStyle(ChatFormatting.YELLOW));
            return;
        }

        QueueKey key = new QueueKey(player.getUUID(), linkedNetwork);
        NetworkCraftQueue existing = QUEUES.get(key);
        if (existing != null && existing.isRunningInitialPass()) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.autocraft.already_checking")
                    .withStyle(ChatFormatting.AQUA));
            return;
        }

        List<CraftRequest> craftRequests = new ArrayList<>();
        List<MissingItem> alreadyCrafting = new ArrayList<>();
        List<MissingItem> noPattern = new ArrayList<>();

        for (MissingItem entry : sorted) {
            Item item = entry.item();
            long inProgress = handle.getCurrentlyCraftingAmount(item) + getPendingQueuedAmount(linkedNetwork, item);
            long toCraft = entry.missing() - inProgress;
            if (toCraft <= 0) {
                alreadyCrafting.add(entry);
            } else if (handle.isCraftable(item)) {
                craftRequests.add(new CraftRequest(item, toCraft));
            } else {
                noPattern.add(entry);
            }
        }

        if (craftRequests.isEmpty()) {
            if (!alreadyCrafting.isEmpty()) {
                reportAlreadyCraftingStatus(player, handle.type(), alreadyCrafting, noPattern);
                NetworkCraftQueue queue = existing != null
                        ? existing
                        : new NetworkCraftQueue(player.getUUID(), linkedNetwork, handle.type());
                queue.prepareForStructureBatch(requiredItems);
                for (MissingItem entry : alreadyCrafting) {
                    for (Object token : handle.getActiveJobTokens(entry.item())) {
                        queue.addTrackedJob(entry.item(), entry.missing(), token);
                    }
                }
                if (queue.hasPendingOrTrackedWork()) {
                    QUEUES.put(key, queue);
                }
            } else {
                StructurePaster.reportMissingMaterials(player, sorted, null);
                player.sendSystemMessage(Component.translatable("message.netpaste.autocraft.no_patterns_hint")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            return;
        }

        NetworkCraftQueue queue = existing;
        if (queue == null) {
            queue = new NetworkCraftQueue(player.getUUID(), linkedNetwork, handle.type());
            QUEUES.put(key, queue);
        }
        queue.prepareForStructureBatch(requiredItems);
        for (MissingItem entry : alreadyCrafting) {
            for (Object token : handle.getActiveJobTokens(entry.item())) {
                queue.addTrackedJob(entry.item(), entry.missing(), token);
            }
        }
        queue.startInitialPass(craftRequests, alreadyCrafting, noPattern);
        player.sendOverlayMessage(Component.translatable(
                "message.netpaste.autocraft.checking",
                craftRequests.size(),
                handle.type().displayName()
        ).withStyle(ChatFormatting.AQUA));
    }

    private static void reportAlreadyCraftingStatus(
            ServerPlayer player,
            NetworkProviderType providerType,
            List<MissingItem> alreadyCrafting,
            List<MissingItem> noPattern
    ) {
        if (noPattern.isEmpty()) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.autocraft.overlay_already_crafting",
                    alreadyCrafting.size()
            ).withStyle(ChatFormatting.AQUA));
        } else {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.autocraft.overlay_already_crafting_partial",
                    alreadyCrafting.size(),
                    noPattern.size()
            ).withStyle(ChatFormatting.YELLOW));
        }

        player.sendSystemMessage(Component.translatable(
                "message.netpaste.autocraft.header",
                providerType.displayName()
        ).withStyle(ChatFormatting.AQUA));
        sendMissingItemListLine(
                player,
                "message.netpaste.autocraft.line_already_crafting",
                alreadyCrafting,
                ChatFormatting.AQUA
        );
        if (!noPattern.isEmpty()) {
            sendNoPatternLines(player, noPattern);
        }
    }

    private static void sendMissingItemListLine(
            ServerPlayer player,
            String translationKey,
            List<MissingItem> items,
            ChatFormatting color
    ) {
        List<CraftRequest> requests = new ArrayList<>(items.size());
        for (MissingItem item : items) {
            requests.add(new CraftRequest(item.item(), item.missing()));
        }
        sendRequestListLine(player, translationKey, requests, color);
    }

    private static void sendRequestListLine(
            ServerPlayer player,
            String translationKey,
            List<CraftRequest> items,
            ChatFormatting color
    ) {
        if (items.isEmpty()) {
            return;
        }
        Component summary = formatRequestList(items);
        player.sendSystemMessage(Component.translatable(translationKey, summary).withStyle(color));
    }

    private static void sendNoPatternLines(ServerPlayer player, List<MissingItem> noPattern) {
        int count = Math.min(noPattern.size(), MAX_CHAT_ITEMS);
        for (int i = 0; i < count; i++) {
            MissingItem entry = noPattern.get(i);
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.autocraft.line_no_pattern",
                    entry.missing(),
                    itemDisplayName(entry.item()),
                    entry.available(),
                    entry.needed()
            ).withStyle(ChatFormatting.RED));
        }
        if (noPattern.size() > MAX_CHAT_ITEMS) {
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.autocraft.more_items",
                    noPattern.size() - MAX_CHAT_ITEMS
            ).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static Component formatRequestList(List<CraftRequest> items) {
        MutableComponent combined = Component.empty();
        int shown = Math.min(items.size(), MAX_INLINE_ITEMS);
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                combined.append(Component.literal(", "));
            }
            CraftRequest req = items.get(i);
            combined.append(Component.literal(req.amount() + "x ").append(itemDisplayName(req.item())));
        }
        if (items.size() > MAX_INLINE_ITEMS) {
            combined.append(Component.translatable(
                    "message.netpaste.autocraft.and_more_inline",
                    items.size() - MAX_INLINE_ITEMS
            ));
        }
        return combined;
    }

    private static Component formatMissingIngredients(List<MissingIngredient> missingIngredients) {
        MutableComponent combined = Component.empty();
        for (int i = 0; i < missingIngredients.size(); i++) {
            if (i > 0) {
                combined.append(Component.literal(", "));
            }
            MissingIngredient ing = missingIngredients.get(i);
            combined.append(Component.literal(ing.amount() + "x ").append(ing.name()));
        }
        return combined;
    }

    private static Component itemDisplayName(Item item) {
        return item.getDefaultInstance().getHoverName();
    }

    private record QueueKey(UUID playerId, LinkedNetwork network) {}

    private record CraftRequest(Item item, long amount) {}

    private record OverflowEntry(Item item, long amount, long requiredBytes) {}

    private record FailedCraft(CraftRequest request, CraftFailureReason reason, List<MissingIngredient> missingIngredients) {}

    private record TrackedJob(Item item, long amount, Object token) {}

    private static final class NetworkCraftQueue {
        private final UUID playerId;
        private final LinkedNetwork linkedNetwork;
        private final NetworkProviderType providerType;

        private final Deque<CraftRequest> initialPassPending = new ArrayDeque<>();
        private final List<CraftRequest> initialStarted = new ArrayList<>();
        private final List<CraftRequest> initialWaiting = new ArrayList<>();
        private final List<FailedCraft> initialFailed = new ArrayList<>();
        private final List<MissingItem> initialAlreadyCrafting = new ArrayList<>();
        private final List<MissingItem> initialNoPattern = new ArrayList<>();
        private boolean runningInitialPass;

        private final List<OverflowEntry> overflowQueue = new ArrayList<>();
        private int overflowPollCooldown;

        private final Map<Item, Integer> structureRequiredItems = new LinkedHashMap<>();
        private final List<TrackedJob> trackedJobs = new ArrayList<>();
        private int completedJobCount;
        private int cancelledJobCount;
        private int watchPollCooldown;
        private int unavailableWatchTicks;
        private int totalWatchTicks;

        @Nullable
        private CraftRequest activeRequest;
        @Nullable
        private PendingCraftCalculation activeCalc;
        private boolean activeFromOverflow;
        private int calcTicks;

        @Nullable
        private Object settlingToken;
        private int settleTicks;

        private NetworkCraftQueue(UUID playerId, LinkedNetwork linkedNetwork, NetworkProviderType providerType) {
            this.playerId = playerId;
            this.linkedNetwork = linkedNetwork;
            this.providerType = providerType;
        }

        private boolean isRunningInitialPass() {
            return runningInitialPass;
        }

        private int getTrackedJobCount() {
            return trackedJobs.size();
        }

        private boolean hasPendingOrTrackedWork() {
            return runningInitialPass
                    || activeRequest != null
                    || !initialPassPending.isEmpty()
                    || !overflowQueue.isEmpty()
                    || !trackedJobs.isEmpty();
        }

        private boolean isWatchOnly() {
            return !runningInitialPass && activeRequest == null && overflowQueue.isEmpty();
        }

        private boolean isWatchOnlyIdle() {
            return isWatchOnly() && trackedJobs.isEmpty();
        }

        private void prepareForStructureBatch(Map<Item, Integer> requiredItems) {
            if (!hasPendingOrTrackedWork()) {
                completedJobCount = 0;
                cancelledJobCount = 0;
                unavailableWatchTicks = 0;
                totalWatchTicks = 0;
            }
            structureRequiredItems.clear();
            structureRequiredItems.putAll(requiredItems);
            watchPollCooldown = WATCH_POLL_INTERVAL_TICKS;
        }

        private void addTrackedJob(Item item, long amount, @Nullable Object token) {
            if (token == null) {
                return;
            }
            for (TrackedJob existing : trackedJobs) {
                if (Objects.equals(existing.token(), token)) {
                    return;
                }
            }
            trackedJobs.add(new TrackedJob(item, amount, token));
        }

        private void clearWatchState() {
            structureRequiredItems.clear();
            trackedJobs.clear();
            completedJobCount = 0;
            cancelledJobCount = 0;
            watchPollCooldown = 0;
            unavailableWatchTicks = 0;
            totalWatchTicks = 0;
        }

        private void startInitialPass(
                List<CraftRequest> craftRequests,
                List<MissingItem> alreadyCrafting,
                List<MissingItem> noPattern
        ) {
            initialPassPending.clear();
            initialPassPending.addAll(craftRequests);
            initialStarted.clear();
            initialWaiting.clear();
            initialFailed.clear();
            initialAlreadyCrafting.clear();
            initialAlreadyCrafting.addAll(alreadyCrafting);
            initialNoPattern.clear();
            initialNoPattern.addAll(noPattern);
            runningInitialPass = true;
        }

        private long getPendingAmount(Item item) {
            long total = 0;
            if (activeRequest != null && activeRequest.item() == item) {
                total += activeRequest.amount();
            }
            for (CraftRequest req : initialPassPending) {
                if (req.item() == item) {
                    total += req.amount();
                }
            }
            for (OverflowEntry entry : overflowQueue) {
                if (entry.item() == item) {
                    total += entry.amount();
                }
            }
            return total;
        }

        private int cancelAll() {
            int count = (activeRequest != null ? 1 : 0) + initialPassPending.size() + overflowQueue.size();
            if (activeCalc != null) {
                activeCalc.cancel();
                activeCalc = null;
            }
            activeRequest = null;
            calcTicks = 0;
            settlingToken = null;
            settleTicks = 0;
            initialPassPending.clear();
            overflowQueue.clear();
            runningInitialPass = false;
            clearWatchState();
            return count;
        }

        /**
         * Advances the queue by one server tick.
         *
         * @return {@code true} if this queue is finished or aborted and should be removed
         */
        private boolean tick(MinecraftServer server) {
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                cancelAll();
                return true;
            }

            if (activeCalc != null) {
                calcTicks++;
                if (!activeCalc.isDone()) {
                    if (calcTicks >= MAX_CALCULATION_TICKS) {
                        activeCalc.cancel();
                        activeCalc = null;
                        calcTicks = 0;
                        CraftRequest timedOut = activeRequest;
                        activeRequest = null;
                        if (timedOut != null) {
                            handleFailure(
                                    player,
                                    timedOut,
                                    activeFromOverflow,
                                    new CraftSubmitOutcome.Failed(CraftFailureReason.CALCULATION_TIMEOUT)
                            );
                        }
                    } else {
                        return false;
                    }
                } else {
                    NetworkAccessResult netResult = StorageNetworkManager.resolve(linkedNetwork, player);
                    if (netResult instanceof NetworkAccessResult.Failed failed) {
                        activeCalc.cancel();
                        activeCalc = null;
                        calcTicks = 0;
                        return abortOnNetworkLoss(player, failed.reason().message());
                    }

                    StorageNetworkHandle liveHandle = ((NetworkAccessResult.Connected) netResult).handle();
                    CraftSubmitOutcome outcome = activeCalc.submit(liveHandle, player);
                    activeCalc = null;
                    calcTicks = 0;

                    CraftRequest finishedReq = activeRequest;
                    activeRequest = null;
                    if (finishedReq != null) {
                        handleSubmitOutcome(player, liveHandle, finishedReq, activeFromOverflow, outcome);
                    }
                }
            }

            if (settlingToken != null) {
                settleTicks++;
                NetworkAccessResult netResult = StorageNetworkManager.resolve(linkedNetwork, player);
                if (netResult instanceof NetworkAccessResult.Connected connected
                        && connected.handle().isCraftSettling(settlingToken)
                        && settleTicks < MAX_SETTLE_TICKS) {
                    return false;
                }
                settlingToken = null;
                settleTicks = 0;
            }

            if (runningInitialPass) {
                return stepInitialPass(player);
            }
            if (!overflowQueue.isEmpty()) {
                return stepOverflowQueue(player);
            }
            return stepCompletionWatch(player);
        }

        private boolean stepInitialPass(ServerPlayer player) {
            if (!initialPassPending.isEmpty()) {
                NetworkAccessResult netResult = StorageNetworkManager.resolve(linkedNetwork, player);
                if (netResult instanceof NetworkAccessResult.Failed failed) {
                    return abortOnNetworkLoss(player, failed.reason().message());
                }

                if (!(player.level() instanceof ServerLevel serverLevel)) {
                    return abortOnNetworkLoss(player, CraftFailureReason.NETWORK_UNAVAILABLE.message());
                }

                StorageNetworkHandle liveHandle = ((NetworkAccessResult.Connected) netResult).handle();
                CraftRequest next = initialPassPending.removeFirst();
                activeRequest = next;
                activeFromOverflow = false;
                calcTicks = 0;
                activeCalc = liveHandle.beginCraftCalculation(serverLevel, player, next.item(), next.amount());
                return false;
            }

            sendInitialSummary(player);
            clearInitialSummaryState();
            runningInitialPass = false;

            if (!overflowQueue.isEmpty()) {
                overflowPollCooldown = OVERFLOW_POLL_INTERVAL_TICKS;
                watchPollCooldown = WATCH_POLL_INTERVAL_TICKS;
                return false;
            }
            if (!trackedJobs.isEmpty()) {
                watchPollCooldown = WATCH_POLL_INTERVAL_TICKS;
                return false;
            }
            return true;
        }

        private boolean stepOverflowQueue(ServerPlayer player) {
            if (overflowQueue.isEmpty()) {
                return trackedJobs.isEmpty();
            }
            if (overflowPollCooldown > 0) {
                overflowPollCooldown--;
                return false;
            }
            overflowPollCooldown = OVERFLOW_POLL_INTERVAL_TICKS;

            NetworkAccessResult netResult = StorageNetworkManager.resolve(linkedNetwork, player);
            if (netResult instanceof NetworkAccessResult.Failed failed) {
                int dropped = overflowQueue.size();
                overflowQueue.clear();
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.overflow_stopped",
                        failed.reason().message(),
                        dropped
                ).withStyle(ChatFormatting.YELLOW));
                if (!trackedJobs.isEmpty() && isTransientWatchFailure(failed.reason())) {
                    watchPollCooldown = WATCH_POLL_INTERVAL_TICKS;
                    return false;
                }
                return true;
            }

            if (!(player.level() instanceof ServerLevel serverLevel)) {
                return false;
            }

            StorageNetworkHandle liveHandle = ((NetworkAccessResult.Connected) netResult).handle();
            pollTrackedJobs(liveHandle);

            int matchIndex = -1;
            for (int i = 0; i < overflowQueue.size(); i++) {
                OverflowEntry candidate = overflowQueue.get(i);
                long minBytes = Math.max(1L, candidate.requiredBytes());
                if (liveHandle.hasIdleCraftingCapacity(player, minBytes)) {
                    matchIndex = i;
                    break;
                }
            }
            if (matchIndex < 0) {
                return false;
            }

            OverflowEntry entry = overflowQueue.remove(matchIndex);
            activeRequest = new CraftRequest(entry.item(), entry.amount());
            activeFromOverflow = true;
            calcTicks = 0;
            activeCalc = liveHandle.beginCraftCalculation(serverLevel, player, entry.item(), entry.amount());
            return false;
        }

        private boolean stepCompletionWatch(ServerPlayer player) {
            if (trackedJobs.isEmpty()) {
                return true;
            }
            totalWatchTicks++;
            if (totalWatchTicks >= MAX_WATCH_TICKS) {
                return true;
            }
            if (watchPollCooldown > 0) {
                watchPollCooldown--;
                return false;
            }
            watchPollCooldown = WATCH_POLL_INTERVAL_TICKS;

            NetworkAccessResult netResult = StorageNetworkManager.resolveForMonitoring(linkedNetwork, player);
            if (netResult instanceof NetworkAccessResult.Failed failed) {
                if (failed.reason() == FailureReason.CHUNK_UNLOADED
                        || failed.reason() == FailureReason.NETWORK_OFFLINE) {
                    unavailableWatchTicks += WATCH_POLL_INTERVAL_TICKS;
                    return unavailableWatchTicks >= MAX_UNAVAILABLE_WATCH_TICKS;
                }
                return true;
            }

            unavailableWatchTicks = 0;
            StorageNetworkHandle liveHandle = ((NetworkAccessResult.Connected) netResult).handle();
            pollTrackedJobs(liveHandle);
            if (!trackedJobs.isEmpty()) {
                return false;
            }

            List<MissingItem> stillMissing = computeStillMissing(player, liveHandle);
            notifyCraftsFinished(player, stillMissing);
            MaterialPreviewService.clearPlayerCooldown(player.getUUID());
            return true;
        }

        private void pollTrackedJobs(StorageNetworkHandle liveHandle) {
            Iterator<TrackedJob> it = trackedJobs.iterator();
            while (it.hasNext()) {
                TrackedJob job = it.next();
                CraftJobState state = liveHandle.getCraftJobState(job.token());
                switch (state) {
                    case RUNNING -> {}
                    case COMPLETED -> {
                        completedJobCount++;
                        it.remove();
                    }
                    case CANCELLED -> {
                        cancelledJobCount++;
                        it.remove();
                    }
                }
            }
        }

        private List<MissingItem> computeStillMissing(ServerPlayer player, StorageNetworkHandle liveHandle) {
            List<MissingItem> stillMissing = new ArrayList<>();
            for (Map.Entry<Item, Integer> req : structureRequiredItems.entrySet()) {
                Item item = req.getKey();
                int needed = req.getValue();
                int fromNet = (int) Math.min(needed, liveHandle.extractItem(item, needed, player, true));
                int rem = needed - fromNet;
                int fromInv = rem > 0 ? Math.min(rem, PlayerInventoryExtractor.countAvailable(player, item)) : 0;
                int missing = needed - fromNet - fromInv;
                if (missing > 0) {
                    stillMissing.add(new MissingItem(item, needed, fromNet + fromInv, missing));
                }
            }
            stillMissing.sort(Comparator
                    .comparingInt(MissingItem::missing)
                    .reversed()
                    .thenComparing(entry -> entry.item().getDefaultInstance().getHoverName().getString()));
            return stillMissing;
        }

        private void notifyCraftsFinished(ServerPlayer player, List<MissingItem> stillMissing) {
            if (stillMissing.isEmpty()) {
                PacketDistributor.sendToPlayer(
                        player,
                        new CraftCompleteNotificationPayload(true, 0, providerType)
                );
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.autocraft.complete_ready_overlay",
                        providerType.displayName()
                ).withStyle(ChatFormatting.GREEN));
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.complete_ready_chat",
                        providerType.displayName()
                ).withStyle(ChatFormatting.GREEN));
                return;
            }

            if (completedJobCount == 0 && cancelledJobCount > 0) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.autocraft.complete_cancelled_overlay",
                        stillMissing.size()
                ).withStyle(ChatFormatting.YELLOW));
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.complete_cancelled_chat",
                        providerType.displayName(),
                        stillMissing.size()
                ).withStyle(ChatFormatting.YELLOW));
                return;
            }

            PacketDistributor.sendToPlayer(
                    player,
                    new CraftCompleteNotificationPayload(false, stillMissing.size(), providerType)
            );
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.autocraft.complete_partial_overlay",
                    stillMissing.size()
            ).withStyle(ChatFormatting.YELLOW));
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.autocraft.complete_partial_chat",
                    providerType.displayName(),
                    stillMissing.size()
            ).withStyle(ChatFormatting.YELLOW));
            sendMissingItemListLine(
                    player,
                    "message.netpaste.autocraft.complete_still_missing",
                    stillMissing,
                    ChatFormatting.GRAY
            );
        }

        private static boolean isTransientWatchFailure(FailureReason reason) {
            return reason == FailureReason.OUT_OF_RANGE
                    || reason == FailureReason.CHUNK_UNLOADED
                    || reason == FailureReason.NETWORK_OFFLINE;
        }

        private void handleSubmitOutcome(
                ServerPlayer player,
                StorageNetworkHandle liveHandle,
                CraftRequest request,
                boolean fromOverflow,
                CraftSubmitOutcome outcome
        ) {
            switch (outcome) {
                case CraftSubmitOutcome.Started started -> {
                    addTrackedJob(request.item(), request.amount(), started.jobToken());
                    if (fromOverflow) {
                        if (overflowQueue.isEmpty()) {
                            player.sendSystemMessage(Component.translatable(
                                    "message.netpaste.autocraft.overflow_started_last",
                                    request.amount(),
                                    itemDisplayName(request.item())
                            ).withStyle(ChatFormatting.GREEN));
                        } else {
                            player.sendSystemMessage(Component.translatable(
                                    "message.netpaste.autocraft.overflow_started",
                                    request.amount(),
                                    itemDisplayName(request.item()),
                                    overflowQueue.size()
                            ).withStyle(ChatFormatting.GREEN));
                        }
                    } else {
                        initialStarted.add(request);
                    }
                    if (started.settleToken() != null) {
                        settlingToken = started.settleToken();
                        settleTicks = 0;
                    }
                    overflowPollCooldown = 0;
                }
                case CraftSubmitOutcome.WaitForCapacity wait -> {
                    overflowQueue.add(new OverflowEntry(request.item(), request.amount(), wait.requiredBytes()));
                    if (!fromOverflow) {
                        initialWaiting.add(request);
                        if (!liveHandle.hasIdleCraftingCapacity(player, 1L)) {
                            while (!initialPassPending.isEmpty()) {
                                CraftRequest remaining = initialPassPending.removeFirst();
                                overflowQueue.add(new OverflowEntry(remaining.item(), remaining.amount(), 0L));
                                initialWaiting.add(remaining);
                            }
                        }
                    }
                    overflowPollCooldown = OVERFLOW_POLL_INTERVAL_TICKS;
                }
                case CraftSubmitOutcome.Failed failed -> {
                    handleFailure(player, request, fromOverflow, failed);
                    if (!fromOverflow && (failed.reason() == CraftFailureReason.NO_CPU
                            || failed.reason() == CraftFailureReason.NO_PERMISSION)) {
                        while (!initialPassPending.isEmpty()) {
                            CraftRequest remaining = initialPassPending.removeFirst();
                            initialFailed.add(new FailedCraft(remaining, failed.reason(), List.of()));
                        }
                    }
                }
            }
        }

        private void handleFailure(
                ServerPlayer player,
                CraftRequest request,
                boolean fromOverflow,
                CraftSubmitOutcome.Failed failed
        ) {
            if (!fromOverflow) {
                initialFailed.add(new FailedCraft(request, failed.reason(), failed.missingIngredients()));
                return;
            }

            if (failed.missingIngredients().isEmpty()) {
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.overflow_failed",
                        request.amount(),
                        itemDisplayName(request.item()),
                        failed.reason().message()
                ).withStyle(ChatFormatting.YELLOW));
            } else {
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.overflow_failed_missing",
                        request.amount(),
                        itemDisplayName(request.item()),
                        failed.reason().message(),
                        formatMissingIngredients(failed.missingIngredients())
                ).withStyle(ChatFormatting.YELLOW));
            }
        }

        private boolean abortOnNetworkLoss(ServerPlayer player, Component reason) {
            if (runningInitialPass) {
                if (activeRequest != null && !activeFromOverflow) {
                    initialFailed.add(new FailedCraft(activeRequest, CraftFailureReason.NETWORK_UNAVAILABLE, List.of()));
                    activeRequest = null;
                }
                while (!initialPassPending.isEmpty()) {
                    CraftRequest remaining = initialPassPending.removeFirst();
                    initialFailed.add(new FailedCraft(remaining, CraftFailureReason.NETWORK_UNAVAILABLE, List.of()));
                }
                sendInitialSummary(player);
                clearInitialSummaryState();
                runningInitialPass = false;
            }
            int droppedOverflow = overflowQueue.size();
            overflowQueue.clear();
            if (droppedOverflow > 0) {
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.overflow_stopped",
                        reason,
                        droppedOverflow
                ).withStyle(ChatFormatting.YELLOW));
            }
            return true;
        }

        private void sendInitialSummary(ServerPlayer player) {
            int startedCount = initialStarted.size();
            int waitingCount = initialWaiting.size();
            int alreadyCount = initialAlreadyCrafting.size();
            int failedCount = initialFailed.size();
            int noPatternCount = initialNoPattern.size();

            int positiveCount = startedCount + waitingCount + alreadyCount;
            int issueCount = failedCount + noPatternCount;

            if (positiveCount > 0 && issueCount == 0) {
                if (startedCount > 0 && waitingCount > 0) {
                    player.sendOverlayMessage(Component.translatable(
                            "message.netpaste.autocraft.overlay_queued_and_waiting",
                            startedCount,
                            waitingCount
                    ).withStyle(ChatFormatting.GREEN));
                } else if (startedCount > 0) {
                    player.sendOverlayMessage(Component.translatable(
                            "message.netpaste.autocraft.overlay_queued",
                            startedCount,
                            providerType.displayName()
                    ).withStyle(ChatFormatting.GREEN));
                } else if (waitingCount > 0) {
                    player.sendOverlayMessage(Component.translatable(
                            "message.netpaste.autocraft.overlay_waiting",
                            waitingCount
                    ).withStyle(ChatFormatting.AQUA));
                } else {
                    player.sendOverlayMessage(Component.translatable(
                            "message.netpaste.autocraft.overlay_already_crafting",
                            alreadyCount
                    ).withStyle(ChatFormatting.AQUA));
                }
            } else if (positiveCount > 0) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.autocraft.overlay_partial",
                        startedCount + waitingCount,
                        issueCount
                ).withStyle(ChatFormatting.YELLOW));
            } else {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.autocraft.overlay_none",
                        issueCount
                ).withStyle(ChatFormatting.RED));
            }

            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.autocraft.header",
                    providerType.displayName()
            ).withStyle(positiveCount > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));

            sendRequestListLine(player, "message.netpaste.autocraft.line_queued", initialStarted, ChatFormatting.GREEN);
            if (!initialWaiting.isEmpty()) {
                sendRequestListLine(player, "message.netpaste.autocraft.line_waiting", initialWaiting, ChatFormatting.AQUA);
                player.sendSystemMessage(Component.translatable("message.netpaste.autocraft.waiting_hint")
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            sendMissingItemListLine(
                    player,
                    "message.netpaste.autocraft.line_already_crafting",
                    initialAlreadyCrafting,
                    ChatFormatting.AQUA
            );

            int failedShown = Math.min(initialFailed.size(), MAX_CHAT_ITEMS);
            for (int i = 0; i < failedShown; i++) {
                FailedCraft entry = initialFailed.get(i);
                if (entry.missingIngredients().isEmpty()) {
                    player.sendSystemMessage(Component.translatable(
                            "message.netpaste.autocraft.line_failed",
                            entry.request().amount(),
                            itemDisplayName(entry.request().item()),
                            entry.reason().message()
                    ).withStyle(ChatFormatting.YELLOW));
                } else {
                    player.sendSystemMessage(Component.translatable(
                            "message.netpaste.autocraft.line_failed_missing",
                            entry.request().amount(),
                            itemDisplayName(entry.request().item()),
                            entry.reason().message(),
                            formatMissingIngredients(entry.missingIngredients())
                    ).withStyle(ChatFormatting.YELLOW));
                }
            }
            if (initialFailed.size() > MAX_CHAT_ITEMS) {
                player.sendSystemMessage(Component.translatable(
                        "message.netpaste.autocraft.more_items",
                        initialFailed.size() - MAX_CHAT_ITEMS
                ).withStyle(ChatFormatting.DARK_GRAY));
            }

            if (!initialNoPattern.isEmpty()) {
                sendNoPatternLines(player, initialNoPattern);
            }
        }

        private void clearInitialSummaryState() {
            initialStarted.clear();
            initialWaiting.clear();
            initialFailed.clear();
            initialAlreadyCrafting.clear();
            initialNoPattern.clear();
        }
    }
}
