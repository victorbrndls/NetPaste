package com.victorbrndls.netpaste.paste;

import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.network.MaterialPreviewRequestPayload;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload.MaterialEntry;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload.Summary;
import com.victorbrndls.netpaste.paste.PastePlanner.PastePlan;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkAccessResult.FailureReason;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Evaluates live material availability, active crafting, and autocraftability for pre-paste HUD queries.
 */
public final class MaterialPreviewService {
    private static final long MIN_REQUEST_INTERVAL_TICKS = 4L;
    private static final int MAX_PAYLOAD_ENTRIES = 64;

    private static final Map<UUID, Long> LAST_REQUEST_TICK = new HashMap<>();

    private MaterialPreviewService() {}

    public static void clearPlayerCooldown(UUID playerId) {
        LAST_REQUEST_TICK.remove(playerId);
    }

    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_REQUEST_TICK.remove(event.getEntity().getUUID());
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        LAST_REQUEST_TICK.clear();
    }

    public static void handleRequest(MaterialPreviewRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)) {
            return;
        }

        long gameTime = level.getGameTime();
        Long lastTick = LAST_REQUEST_TICK.get(player.getUUID());
        if (lastTick != null && gameTime >= lastTick && gameTime - lastTick < MIN_REQUEST_INTERVAL_TICKS) {
            return;
        }

        NetPasteToolItem.ActiveStructure active = NetPasteToolItem.resolveActiveStructure(player);
        if (active == null || NetPasteToolItem.isCreativeTool(active.toolStack())) {
            return;
        }

        double maxDist = Math.max(NetPasteToolItem.MAX_REACH, player.blockInteractionRange()) + 4.0;
        if (player.getEyePosition().distanceToSqr(Vec3.atCenterOf(payload.clickedPos())) > maxDist * maxDist) {
            return;
        }

        LAST_REQUEST_TICK.put(player.getUUID(), gameTime);

        CopiedStructure structure = active.structure();
        Rotation rotation = NetPasteToolItem.getRotation(active.sourceStack());
        PastePlan plan = PastePlanner.plan(level, structure, rotation, payload.clickedPos(), payload.clickedFace());

        LinkedNetwork linked = active.toolStack().get(ModDataComponents.LINKED_NETWORK);
        NetworkAccessResult netResult = StorageNetworkManager.resolve(linked, player);
        StorageNetworkHandle handle = netResult instanceof NetworkAccessResult.Connected connected
                ? connected.handle()
                : null;

        Optional<NetworkProviderType> providerType = linked != null ? Optional.of(linked.type()) : Optional.empty();
        Optional<FailureReason> networkFailure = netResult instanceof NetworkAccessResult.Failed failed
                ? Optional.of(failed.reason())
                : Optional.empty();
        boolean canAutocraft = handle != null && linked != null && handle.hasAutocraftingPermission(player);

        List<MaterialEntry> entries = new ArrayList<>(plan.requiredItems().size());
        int readyTypes = 0;
        int craftingTypes = 0;
        int autocraftableTypes = 0;
        int missingTypes = 0;

        for (Map.Entry<Item, Integer> req : plan.requiredItems().entrySet()) {
            Item item = req.getKey();
            int required = req.getValue();

            int fromNet = handle != null
                    ? (int) Math.min(required, handle.extractItem(item, required, player, true))
                    : 0;
            int rem = required - fromNet;
            int fromInv = rem > 0
                    ? Math.min(rem, PlayerInventoryExtractor.countAvailable(player, item))
                    : 0;
            int available = fromNet + fromInv;
            int missing = required - available;

            int crafting = 0;
            int autocraftable = 0;
            if (missing > 0 && handle != null && linked != null) {
                long inProgress = handle.getCurrentlyCraftingAmount(item)
                        + AutocraftQueueManager.getPendingQueuedAmount(linked, item);
                crafting = (int) Math.min(missing, Math.max(0L, inProgress));
                int remAfterCraft = missing - crafting;
                if (remAfterCraft > 0 && canAutocraft && handle.isCraftable(item)) {
                    autocraftable = remAfterCraft;
                }
            }

            int unavailable = missing - crafting - autocraftable;
            if (unavailable > 0) {
                missingTypes++;
            } else if (autocraftable > 0) {
                autocraftableTypes++;
            } else if (crafting > 0) {
                craftingTypes++;
            } else {
                readyTypes++;
            }

            entries.add(new MaterialEntry(item, required, available, crafting, autocraftable));
        }

        entries.sort(Comparator
                .comparingInt(MaterialPreviewService::urgencyRank)
                .thenComparingInt((MaterialEntry e) -> -primarySortQuantity(e))
                .thenComparing(e -> BuiltInRegistries.ITEM.getKey(e.item())));

        if (entries.size() > MAX_PAYLOAD_ENTRIES) {
            entries = entries.subList(0, MAX_PAYLOAD_ENTRIES);
        }

        Summary summary = new Summary(
                plan.requiredItems().size(),
                readyTypes,
                craftingTypes,
                autocraftableTypes,
                missingTypes
        );

        PacketDistributor.sendToPlayer(player, new MaterialPreviewResponsePayload(
                payload.requestId(),
                plan.placeableBlocks(),
                plan.skippedBlocks(),
                providerType,
                networkFailure,
                canAutocraft,
                summary,
                entries
        ));
    }

    private static int urgencyRank(MaterialEntry entry) {
        if (entry.unavailable() > 0) {
            return 0;
        }
        if (entry.autocraftable() > 0) {
            return 1;
        }
        if (entry.crafting() > 0) {
            return 2;
        }
        return 3;
    }

    private static int primarySortQuantity(MaterialEntry entry) {
        if (entry.unavailable() > 0) {
            return entry.unavailable();
        }
        if (entry.autocraftable() > 0) {
            return entry.autocraftable();
        }
        if (entry.crafting() > 0) {
            return entry.crafting();
        }
        return entry.required();
    }
}
