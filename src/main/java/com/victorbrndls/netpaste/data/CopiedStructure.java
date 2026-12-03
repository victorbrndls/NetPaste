package com.victorbrndls.netpaste.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Immutable palette-encoded snapshot of non-air blocks captured between two corners.
 */
public record CopiedStructure(Vec3i size, List<BlockState> palette, List<BlockEntry> blocks) {

    public static final Codec<CopiedStructure> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Vec3i.CODEC.fieldOf("size").forGetter(CopiedStructure::size),
            BlockState.CODEC.listOf().fieldOf("palette").forGetter(CopiedStructure::palette),
            BlockEntry.CODEC.listOf().fieldOf("blocks").forGetter(CopiedStructure::blocks)
    ).apply(instance, CopiedStructure::new));

    public static final StreamCodec<ByteBuf, CopiedStructure> STREAM_CODEC = StreamCodec.composite(
            Vec3i.STREAM_CODEC, CopiedStructure::size,
            ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY).apply(ByteBufCodecs.list()), CopiedStructure::palette,
            BlockEntry.STREAM_CODEC.apply(ByteBufCodecs.list()), CopiedStructure::blocks,
            CopiedStructure::new
    );

    public CopiedStructure {
        palette = List.copyOf(palette);
        blocks = List.copyOf(blocks);
    }

    /**
     * Captures all non-air block states inside the inclusive bounding box defined by two corners.
     */
    public static CopiedStructure capture(Level level, BlockPos corner1, BlockPos corner2) {
        int minX = Math.min(corner1.getX(), corner2.getX());
        int minY = Math.min(corner1.getY(), corner2.getY());
        int minZ = Math.min(corner1.getZ(), corner2.getZ());
        int maxX = Math.max(corner1.getX(), corner2.getX());
        int maxY = Math.max(corner1.getY(), corner2.getY());
        int maxZ = Math.max(corner1.getZ(), corner2.getZ());

        Vec3i size = new Vec3i(maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1);
        List<BlockState> palette = new ArrayList<>();
        Map<BlockState, Integer> paletteIndex = new HashMap<>();
        List<BlockEntry> entries = new ArrayList<>();

        for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            int index = paletteIndex.computeIfAbsent(state, s -> {
                palette.add(s);
                return palette.size() - 1;
            });
            entries.add(new BlockEntry(pos.getX() - minX, pos.getY() - minY, pos.getZ() - minZ, index));
        }

        return new CopiedStructure(size, palette, entries);
    }

    public boolean isEmpty() {
        return blocks.isEmpty();
    }

    public int blockCount() {
        return blocks.size();
    }

    /**
     * Computes the world origin for pasting so the structure sits flush against the clicked block face.
     */
    public BlockPos computePasteOrigin(BlockPos clickedPos, Direction clickedFace) {
        return computePasteOrigin(clickedPos, clickedFace, Rotation.NONE);
    }

    /**
     * Computes the world origin for pasting under the given horizontal rotation so the structure
     * sits flush against the clicked block face and centered along the two tangent axes.
     */
    public BlockPos computePasteOrigin(BlockPos clickedPos, Direction clickedFace, Rotation rotation) {
        Vec3i rSize = rotatedSize(rotation);
        BlockPos base = clickedPos.relative(clickedFace);
        int offsetX = switch (clickedFace) {
            case EAST -> 0;
            case WEST -> -(rSize.getX() - 1);
            default -> -(rSize.getX() / 2);
        };
        int offsetY = switch (clickedFace) {
            case UP -> 0;
            case DOWN -> -(rSize.getY() - 1);
            default -> -(rSize.getY() / 2);
        };
        int offsetZ = switch (clickedFace) {
            case SOUTH -> 0;
            case NORTH -> -(rSize.getZ() - 1);
            default -> -(rSize.getZ() / 2);
        };
        return base.offset(offsetX, offsetY, offsetZ);
    }

    /**
     * Returns the dimensions of this structure after applying the given horizontal rotation.
     */
    public Vec3i rotatedSize(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90, COUNTERCLOCKWISE_90 -> new Vec3i(size.getZ(), size.getY(), size.getX());
            default -> size;
        };
    }

    /**
     * Transforms a local X/Z coordinate into the rotated X coordinate in {@code [0, rotatedSize.x)}.
     */
    public int rotatedX(int x, int z, Rotation rotation) {
        return switch (rotation) {
            case NONE -> x;
            case CLOCKWISE_90 -> (size.getZ() - 1) - z;
            case CLOCKWISE_180 -> (size.getX() - 1) - x;
            case COUNTERCLOCKWISE_90 -> z;
        };
    }

    /**
     * Transforms a local X/Z coordinate into the rotated Z coordinate in {@code [0, rotatedSize.z)}.
     */
    public int rotatedZ(int x, int z, Rotation rotation) {
        return switch (rotation) {
            case NONE -> z;
            case CLOCKWISE_90 -> x;
            case CLOCKWISE_180 -> (size.getZ() - 1) - z;
            case COUNTERCLOCKWISE_90 -> (size.getX() - 1) - x;
        };
    }

    /**
     * Returns the palette with every block state rotated by {@code rotation}.
     */
    @SuppressWarnings("deprecation")
    public List<BlockState> rotatedPalette(Rotation rotation) {
        if (rotation == Rotation.NONE) {
            return palette;
        }
        return palette.stream().map(state -> state.rotate(rotation)).toList();
    }

    /**
     * A single relative block position paired with an index into the structure palette.
     */
    public record BlockEntry(int x, int y, int z, int stateIndex) {
        public static final Codec<BlockEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("x").forGetter(BlockEntry::x),
                Codec.INT.fieldOf("y").forGetter(BlockEntry::y),
                Codec.INT.fieldOf("z").forGetter(BlockEntry::z),
                Codec.INT.fieldOf("s").forGetter(BlockEntry::stateIndex)
        ).apply(instance, BlockEntry::new));

        public static final StreamCodec<ByteBuf, BlockEntry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, BlockEntry::x,
                ByteBufCodecs.VAR_INT, BlockEntry::y,
                ByteBufCodecs.VAR_INT, BlockEntry::z,
                ByteBufCodecs.VAR_INT, BlockEntry::stateIndex,
                BlockEntry::new
        );
    }
}
