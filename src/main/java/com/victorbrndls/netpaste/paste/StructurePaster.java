package com.victorbrndls.netpaste.paste;

import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkAccessResult.FailureReason;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Coordinates Creative and Survival structure pasting with transactional network-first material extraction.
 */
public final class StructurePaster {
    private static final int MAX_MISSING_CHAT_LINES = 10;

    private StructurePaster() {}

    public static void paste(
            ServerLevel level,
            ServerPlayer player,
            ItemStack toolStack,
            CopiedStructure structure,
            Rotation rotation,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        BlockPos origin = structure.computePasteOrigin(clickedPos, clickedFace, rotation);
        List<BlockState> palette = structure.rotatedPalette(rotation);

        if (player.hasInfiniteMaterials()) {
            pasteCreative(level, player, structure, rotation, origin, palette);
            return;
        }

        pasteSurvival(level, player, toolStack, structure, rotation, origin, palette);
    }

    private static void pasteCreative(
            ServerLevel level,
            ServerPlayer player,
            CopiedStructure structure,
            Rotation rotation,
            BlockPos origin,
            List<BlockState> palette
    ) {
        int placed = 0;
        int skipped = 0;

        for (CopiedStructure.BlockEntry entry : structure.blocks()) {
            if (entry.stateIndex() < 0 || entry.stateIndex() >= palette.size()) {
                skipped++;
                continue;
            }
            BlockPos targetPos = origin.offset(
                    structure.rotatedX(entry.x(), entry.z(), rotation),
                    entry.y(),
                    structure.rotatedZ(entry.x(), entry.z(), rotation)
            );
            if (!level.isInWorldBounds(targetPos) || !level.getBlockState(targetPos).canBeReplaced()) {
                skipped++;
                continue;
            }
            if (level.setBlock(targetPos, palette.get(entry.stateIndex()), Block.UPDATE_ALL)) {
                placed++;
            } else {
                skipped++;
            }
        }

        if (skipped == 0) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.pasted", placed).withStyle(ChatFormatting.GREEN));
        } else {
            player.sendOverlayMessage(Component.translatable("message.netpaste.pasted_partial", placed, skipped).withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void pasteSurvival(
            ServerLevel level,
            ServerPlayer player,
            ItemStack toolStack,
            CopiedStructure structure,
            Rotation rotation,
            BlockPos origin,
            List<BlockState> palette
    ) {
        List<CandidatePlacement> candidates = new ArrayList<>();
        Map<BlockPos, BlockState> candidateBlocks = new LinkedHashMap<>();
        int skipped = 0;

        for (CopiedStructure.BlockEntry entry : structure.blocks()) {
            if (entry.stateIndex() < 0 || entry.stateIndex() >= palette.size()) {
                skipped++;
                continue;
            }
            BlockPos targetPos = origin.offset(
                    structure.rotatedX(entry.x(), entry.z(), rotation),
                    entry.y(),
                    structure.rotatedZ(entry.x(), entry.z(), rotation)
            );
            if (!level.isInWorldBounds(targetPos)) {
                skipped++;
                continue;
            }
            BlockState existing = level.getBlockState(targetPos);
            if (!existing.canBeReplaced()) {
                skipped++;
                continue;
            }
            BlockState originalState = palette.get(entry.stateIndex());
            if (BlockItemRequirements.isUnsupportedInSurvival(originalState)) {
                skipped++;
                continue;
            }
            BlockState sanitizedState = BlockItemRequirements.sanitizeForSurvival(originalState);
            if (existing.equals(sanitizedState)) {
                skipped++;
                continue;
            }

            BlockPos immutablePos = targetPos.immutable();
            candidates.add(new CandidatePlacement(immutablePos, originalState, sanitizedState));
            candidateBlocks.put(immutablePos, originalState);
        }

        List<PlannedPlacement> plannedPlacements = new ArrayList<>(candidates.size());
        Map<Item, Integer> requiredItems = new LinkedHashMap<>();

        for (CandidatePlacement candidate : candidates) {
            Optional<Map<Item, Integer>> costOpt = BlockItemRequirements.resolveBlockCost(
                    level,
                    candidate.pos(),
                    candidate.originalState(),
                    candidateBlocks
            );
            if (costOpt.isEmpty()) {
                skipped++;
                continue;
            }
            Map<Item, Integer> cost = costOpt.get();
            plannedPlacements.add(new PlannedPlacement(candidate.pos(), candidate.sanitizedState(), cost));
            for (Map.Entry<Item, Integer> costEntry : cost.entrySet()) {
                requiredItems.merge(costEntry.getKey(), costEntry.getValue(), Integer::sum);
            }
        }

        if (plannedPlacements.isEmpty()) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.pasted_nothing", skipped).withStyle(ChatFormatting.YELLOW));
            return;
        }

        NetworkAccessResult networkResult = StorageNetworkManager.resolve(toolStack, player);
        StorageNetworkHandle networkHandle = networkResult instanceof NetworkAccessResult.Connected connected
                ? connected.handle()
                : null;
        FailureReason networkFailure = networkResult instanceof NetworkAccessResult.Failed failed
                ? failed.reason()
                : null;

        Map<Item, Integer> plannedFromNetwork = new LinkedHashMap<>();
        List<MissingItem> missingItems = new ArrayList<>();

        for (Map.Entry<Item, Integer> req : requiredItems.entrySet()) {
            Item item = req.getKey();
            int needed = req.getValue();
            int fromNet = networkHandle != null
                    ? (int) Math.min(needed, networkHandle.extractItem(item, needed, player, true))
                    : 0;
            int rem = needed - fromNet;
            int fromInv = rem > 0
                    ? Math.min(rem, PlayerInventoryExtractor.countAvailable(player, item))
                    : 0;
            int missing = needed - fromNet - fromInv;

            if (fromNet > 0) {
                plannedFromNetwork.put(item, fromNet);
            }
            if (missing > 0) {
                missingItems.add(new MissingItem(item, needed, fromNet + fromInv, missing));
            }
        }

        if (!missingItems.isEmpty()) {
            LinkedNetwork linkedNetwork = toolStack.get(ModDataComponents.LINKED_NETWORK);
            if (networkHandle != null && linkedNetwork != null) {
                AutocraftQueueManager.handleMissingMaterials(level, player, linkedNetwork, networkHandle, missingItems);
            } else {
                reportMissingMaterials(player, missingItems, networkFailure);
            }
            return;
        }

        Map<Item, Integer> extractedFromNetwork = new LinkedHashMap<>();
        Map<Item, Integer> extractedFromInventory = new LinkedHashMap<>();
        int totalFromNetwork = 0;
        int totalFromInventory = 0;

        for (Map.Entry<Item, Integer> req : requiredItems.entrySet()) {
            Item item = req.getKey();
            int needed = req.getValue();

            int wantNet = plannedFromNetwork.getOrDefault(item, 0);
            int gotNet = (networkHandle != null && wantNet > 0)
                    ? (int) Math.min(wantNet, networkHandle.extractItem(item, wantNet, player, false))
                    : 0;
            if (gotNet > 0) {
                extractedFromNetwork.merge(item, gotNet, Integer::sum);
                totalFromNetwork += gotNet;
            }

            int wantInv = needed - gotNet;
            int gotInv = wantInv > 0 ? PlayerInventoryExtractor.extract(player, item, wantInv) : 0;
            if (gotInv > 0) {
                extractedFromInventory.merge(item, gotInv, Integer::sum);
                totalFromInventory += gotInv;
            }

            if (gotNet + gotInv < needed) {
                rollback(networkHandle, player, extractedFromNetwork, extractedFromInventory);
                Component failMsg = Component.translatable("message.netpaste.extraction_failed").withStyle(ChatFormatting.RED);
                player.sendOverlayMessage(failMsg);
                player.sendSystemMessage(failMsg);
                return;
            }
        }

        int placed = 0;
        Map<Item, Integer> unplacedRefunds = new LinkedHashMap<>();

        for (PlannedPlacement placement : plannedPlacements) {
            if (level.setBlock(placement.pos(), placement.sanitizedState(), Block.UPDATE_ALL)) {
                placed++;
            } else {
                skipped++;
                for (Map.Entry<Item, Integer> costEntry : placement.cost().entrySet()) {
                    unplacedRefunds.merge(costEntry.getKey(), costEntry.getValue(), Integer::sum);
                }
            }
        }

        if (!unplacedRefunds.isEmpty()) {
            for (Map.Entry<Item, Integer> refund : unplacedRefunds.entrySet()) {
                refundItem(networkHandle, player, refund.getKey(), refund.getValue());
            }
        }

        if (totalFromInventory > 0 || !unplacedRefunds.isEmpty()) {
            PlayerInventoryExtractor.syncInventory(player);
        }

        sendPasteSummary(player, placed, skipped, totalFromNetwork, totalFromInventory, networkHandle);
    }

    private static void rollback(
            @Nullable StorageNetworkHandle networkHandle,
            ServerPlayer player,
            Map<Item, Integer> extractedFromNetwork,
            Map<Item, Integer> extractedFromInventory
    ) {
        for (Map.Entry<Item, Integer> entry : extractedFromNetwork.entrySet()) {
            refundItem(networkHandle, player, entry.getKey(), entry.getValue());
        }
        for (Map.Entry<Item, Integer> entry : extractedFromInventory.entrySet()) {
            PlayerInventoryExtractor.giveOrDrop(player, entry.getKey(), entry.getValue());
        }
        PlayerInventoryExtractor.syncInventory(player);
    }

    private static void refundItem(
            @Nullable StorageNetworkHandle networkHandle,
            ServerPlayer player,
            Item item,
            int amount
    ) {
        if (amount <= 0) {
            return;
        }
        int inserted = 0;
        if (networkHandle != null) {
            inserted = (int) Math.min(amount, networkHandle.insertItem(item, amount, player, false));
        }
        int remaining = amount - inserted;
        if (remaining > 0) {
            PlayerInventoryExtractor.giveOrDrop(player, item, remaining);
        }
    }

    static void reportMissingMaterials(
            ServerPlayer player,
            List<MissingItem> missingItems,
            @Nullable FailureReason networkFailure
    ) {
        missingItems.sort(Comparator
                .comparingInt(MissingItem::missing)
                .reversed()
                .thenComparing(entry -> entry.item().getDefaultInstance().getHoverName().getString()));

        if (networkFailure != null && networkFailure != FailureReason.NOT_LINKED) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.missing_materials_overlay_network",
                    networkFailure.message()
            ).withStyle(ChatFormatting.RED));
        } else if (missingItems.size() == 1) {
            MissingItem only = missingItems.getFirst();
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.missing_materials_overlay_single",
                    only.missing(),
                    only.item().getDefaultInstance().getHoverName()
            ).withStyle(ChatFormatting.RED));
        } else {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.missing_materials_overlay",
                    missingItems.size()
            ).withStyle(ChatFormatting.RED));
        }

        if (networkFailure != null && networkFailure != FailureReason.NOT_LINKED) {
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.missing_materials_network_reason",
                    networkFailure.message()
            ).withStyle(ChatFormatting.YELLOW));
        }

        player.sendSystemMessage(Component.translatable("message.netpaste.missing_materials_header")
                .withStyle(ChatFormatting.RED));

        int lines = Math.min(missingItems.size(), MAX_MISSING_CHAT_LINES);
        for (int i = 0; i < lines; i++) {
            MissingItem entry = missingItems.get(i);
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.missing_materials_entry",
                    entry.missing(),
                    entry.item().getDefaultInstance().getHoverName(),
                    entry.available(),
                    entry.needed()
            ).withStyle(ChatFormatting.GRAY));
        }

        if (missingItems.size() > MAX_MISSING_CHAT_LINES) {
            player.sendSystemMessage(Component.translatable(
                    "message.netpaste.missing_materials_more",
                    missingItems.size() - MAX_MISSING_CHAT_LINES
            ).withStyle(ChatFormatting.DARK_GRAY));
        }

        if (networkFailure == FailureReason.NOT_LINKED) {
            player.sendSystemMessage(Component.translatable("message.netpaste.missing_materials_not_linked_hint")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private static void sendPasteSummary(
            ServerPlayer player,
            int placed,
            int skipped,
            int fromNetwork,
            int fromInventory,
            @Nullable StorageNetworkHandle networkHandle
    ) {
        ChatFormatting color = skipped == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW;

        if (fromNetwork > 0 && fromInventory > 0 && networkHandle != null) {
            Component networkName = networkHandle.type().displayName();
            if (skipped == 0) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_mixed",
                        placed, fromNetwork, networkName, fromInventory
                ).withStyle(color));
            } else {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_mixed_partial",
                        placed, skipped, fromNetwork, networkName, fromInventory
                ).withStyle(color));
            }
            return;
        }

        if (fromNetwork > 0 && networkHandle != null) {
            Component networkName = networkHandle.type().displayName();
            if (skipped == 0) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_network",
                        placed, fromNetwork, networkName
                ).withStyle(color));
            } else {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_network_partial",
                        placed, skipped, fromNetwork, networkName
                ).withStyle(color));
            }
            return;
        }

        if (fromInventory > 0) {
            if (skipped == 0) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_inventory",
                        placed, fromInventory
                ).withStyle(color));
            } else {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.pasted_inventory_partial",
                        placed, skipped, fromInventory
                ).withStyle(color));
            }
            return;
        }

        if (skipped == 0) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.pasted", placed).withStyle(color));
        } else {
            player.sendOverlayMessage(Component.translatable("message.netpaste.pasted_partial", placed, skipped).withStyle(color));
        }
    }

    private record CandidatePlacement(BlockPos pos, BlockState originalState, BlockState sanitizedState) {}

    private record PlannedPlacement(BlockPos pos, BlockState sanitizedState, Map<Item, Integer> cost) {}

    record MissingItem(Item item, int needed, int available, int missing) {}
}
