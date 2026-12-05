package com.victorbrndls.netpaste.paste;

import com.victorbrndls.netpaste.data.CopiedStructure;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Resolves placeable block positions, sanitized states, and Survival item costs for a paste preview or execution.
 */
public final class PastePlanner {
    private PastePlanner() {}

    public static PastePlan plan(
            ServerLevel level,
            CopiedStructure structure,
            Rotation rotation,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        return plan(level, structure, rotation, clickedPos, clickedFace, false);
    }

    public static PastePlan plan(
            ServerLevel level,
            CopiedStructure structure,
            Rotation rotation,
            BlockPos clickedPos,
            Direction clickedFace,
            boolean creative
    ) {
        BlockPos origin = structure.computePasteOrigin(clickedPos, clickedFace, rotation);
        List<BlockState> palette = structure.rotatedPalette(rotation);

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
            if (!level.isInWorldBounds(targetPos) || !level.isLoaded(targetPos)) {
                skipped++;
                continue;
            }
            BlockState existing = level.getBlockState(targetPos);
            if (!existing.canBeReplaced()) {
                skipped++;
                continue;
            }
            BlockState originalState = palette.get(entry.stateIndex());
            if (creative) {
                if (originalState.isAir() || existing.equals(originalState)) {
                    skipped++;
                    continue;
                }
                candidates.add(new CandidatePlacement(targetPos.immutable(), originalState, originalState));
                continue;
            }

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

        if (creative) {
            List<PlannedPlacement> creativePlacements = new ArrayList<>(candidates.size());
            for (CandidatePlacement candidate : candidates) {
                creativePlacements.add(new PlannedPlacement(candidate.pos(), candidate.sanitizedState(), Map.of()));
            }
            return new PastePlan(origin, List.copyOf(creativePlacements), Map.of(), skipped);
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

        return new PastePlan(
                origin,
                List.copyOf(plannedPlacements),
                Collections.unmodifiableMap(requiredItems),
                skipped
        );
    }

    private record CandidatePlacement(BlockPos pos, BlockState originalState, BlockState sanitizedState) {}

    public record PlannedPlacement(BlockPos pos, BlockState sanitizedState, Map<Item, Integer> cost) {}

    public record PastePlan(
            BlockPos origin,
            List<PlannedPlacement> placements,
            Map<Item, Integer> requiredItems,
            int skippedBlocks
    ) {
        public boolean isEmpty() {
            return placements.isEmpty();
        }

        public int placeableBlocks() {
            return placements.size();
        }
    }
}
