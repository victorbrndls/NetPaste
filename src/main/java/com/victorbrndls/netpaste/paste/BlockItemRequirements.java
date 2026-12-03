package com.victorbrndls.netpaste.paste;

import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.FrostedIceBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SegmentableBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * Resolves Survival item requirements and state sanitization for pasted blocks.
 */
public final class BlockItemRequirements {
    private BlockItemRequirements() {}

    /**
     * Returns true if {@code state} is a liquid or technical block that cannot be placed legitimately in Survival.
     */
    public static boolean isUnsupportedInSurvival(BlockState state) {
        if (state.isAir()) {
            return true;
        }
        Block block = state.getBlock();
        return block instanceof LiquidBlock
                || block instanceof BaseFireBlock
                || block instanceof NetherPortalBlock
                || block instanceof EndPortalBlock
                || block instanceof EndGatewayBlock
                || block instanceof BubbleColumnBlock
                || block instanceof PistonHeadBlock
                || block instanceof MovingPistonBlock
                || block instanceof FrostedIceBlock;
    }

    /**
     * Strips state properties that would conjure free fluids in Survival (e.g. waterlogged blocks).
     */
    public static BlockState sanitizeForSurvival(BlockState state) {
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return state;
    }

    /**
     * Computes the plain item cost required to place {@code state} at {@code targetPos} in Survival.
     *
     * @return empty if the block has no valid Survival item representation, or a (possibly empty) item->count map
     */
    public static Optional<Map<Item, Integer>> resolveBlockCost(
            ServerLevel level,
            BlockPos targetPos,
            BlockState state,
            Map<BlockPos, BlockState> plannedBlocks
    ) {
        if (isUnsupportedInSurvival(state)) {
            return Optional.empty();
        }

        Block block = state.getBlock();

        // Companion upper half of doors, tall plants, tall seagrass, etc. is free when paired with its lower half.
        if (state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            BlockState below = plannedBlocks.get(targetPos.below());
            if (below != null
                    && below.is(block)
                    && below.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && below.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) {
                return Optional.of(Map.of());
            }
        }

        // Companion head half of a bed is free when paired with its foot half.
        if (block instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
            BlockPos footPos = targetPos.relative(state.getValue(BedBlock.FACING).getOpposite());
            BlockState foot = plannedBlocks.get(footPos);
            if (foot != null && foot.is(block) && foot.getValue(BedBlock.PART) == BedPart.FOOT) {
                return Optional.of(Map.of());
            }
        }

        // Filled flower pots require both the empty pot and the potted plant.
        if (block instanceof FlowerPotBlock pot && pot.getPotted() != Blocks.AIR) {
            Item potItem = pot.getEmptyPot().asItem();
            Item plantItem = pot.getPotted().asItem();
            if (potItem == Items.AIR || plantItem == Items.AIR) {
                return Optional.empty();
            }
            if (potItem == plantItem) {
                return Optional.of(Map.of(potItem, 2));
            }
            return Optional.of(Map.of(potItem, 1, plantItem, 1));
        }

        Item item = resolvePrimaryItem(level, targetPos, state);
        if (item == Items.AIR) {
            return Optional.empty();
        }

        int count = resolveItemCount(block, state);
        return Optional.of(Map.of(item, count));
    }

    private static Item resolvePrimaryItem(ServerLevel level, BlockPos targetPos, BlockState state) {
        Item item = state.getBlock().asItem();
        if (item != Items.AIR) {
            return item;
        }
        return safeCloneItem(level, targetPos, state);
    }

    @SuppressWarnings("deprecation")
    private static Item safeCloneItem(ServerLevel level, BlockPos targetPos, BlockState state) {
        try {
            ItemStack clone = state.getCloneItemStack(level, targetPos, false);
            return clone.isEmpty() ? Items.AIR : clone.getItem();
        } catch (Exception ignored) {
            return Items.AIR;
        }
    }

    private static int resolveItemCount(Block block, BlockState state) {
        if (block instanceof SlabBlock && state.getValue(SlabBlock.TYPE) == SlabType.DOUBLE) {
            return 2;
        }
        if (block instanceof SnowLayerBlock) {
            return state.getValue(SnowLayerBlock.LAYERS);
        }
        if (block instanceof CandleBlock) {
            return state.getValue(CandleBlock.CANDLES);
        }
        if (block instanceof SeaPickleBlock) {
            return state.getValue(SeaPickleBlock.PICKLES);
        }
        if (block instanceof TurtleEggBlock) {
            return state.getValue(TurtleEggBlock.EGGS);
        }
        if (block instanceof SegmentableBlock segmentable) {
            return state.getValue(segmentable.getSegmentAmountProperty());
        }
        if (block instanceof MultifaceBlock) {
            int faceCount = 0;
            for (Direction direction : Direction.values()) {
                if (MultifaceBlock.hasFace(state, direction)) {
                    faceCount++;
                }
            }
            return Math.max(1, faceCount);
        }
        return 1;
    }
}
