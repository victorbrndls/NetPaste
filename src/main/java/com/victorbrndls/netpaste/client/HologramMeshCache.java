package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.data.CopiedStructure;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Caches rotated, internal-face-culled {@link BakedQuad} lists for the currently previewed structure.
 */
public final class HologramMeshCache {
    private static CopiedStructure cachedStructure;
    private static Rotation cachedRotation;
    private static BlockStateModelSet cachedModelSet;
    private static CachedHologramMesh cachedMesh;

    private HologramMeshCache() {}

    public static CachedHologramMesh getOrBuild(
            CopiedStructure structure,
            Rotation rotation,
            BlockStateModelSet modelSet
    ) {
        if (cachedMesh != null
                && cachedRotation == rotation
                && cachedModelSet == modelSet
                && Objects.equals(cachedStructure, structure)) {
            return cachedMesh;
        }

        CachedHologramMesh built = build(structure, rotation, modelSet);
        cachedStructure = structure;
        cachedRotation = rotation;
        cachedModelSet = modelSet;
        cachedMesh = built;
        return built;
    }

    private static CachedHologramMesh build(
            CopiedStructure structure,
            Rotation rotation,
            BlockStateModelSet modelSet
    ) {
        Vec3i rSize = structure.rotatedSize(rotation);
        int sizeX = rSize.getX();
        int sizeY = rSize.getY();
        int sizeZ = rSize.getZ();

        List<BlockState> rPalette = structure.rotatedPalette(rotation);
        BlockState[] grid = new BlockState[sizeX * sizeY * sizeZ];

        record PlacedEntry(int rx, int ry, int rz, BlockState state) {}
        List<PlacedEntry> entries = new ArrayList<>(structure.blockCount());

        for (CopiedStructure.BlockEntry entry : structure.blocks()) {
            if (entry.stateIndex() < 0 || entry.stateIndex() >= rPalette.size()) {
                continue;
            }
            int rx = structure.rotatedX(entry.x(), entry.z(), rotation);
            int ry = entry.y();
            int rz = structure.rotatedZ(entry.x(), entry.z(), rotation);
            if (rx < 0 || rx >= sizeX || ry < 0 || ry >= sizeY || rz < 0 || rz >= sizeZ) {
                continue;
            }
            BlockState state = rPalette.get(entry.stateIndex());
            grid[gridIndex(rx, ry, rz, sizeX, sizeZ)] = state;
            entries.add(new PlacedEntry(rx, ry, rz, state));
        }

        List<BlockMesh> blocks = new ArrayList<>(entries.size());
        List<BlockStateModelPart> parts = new ArrayList<>();
        Direction[] directions = Direction.values();

        for (PlacedEntry entry : entries) {
            BlockState state = entry.state();
            BlockStateModel model = modelSet.get(state);
            parts.clear();
            RandomSource random = RandomSource.create(state.getSeed(BlockPos.ZERO));
            model.collectParts(BlockAndTintGetter.EMPTY, BlockPos.ZERO, state, random, parts);

            List<BakedQuad> visibleQuads = new ArrayList<>();
            int maxTintIndex = -1;
            boolean selfSolid = state.isSolidRender();

            for (Direction dir : directions) {
                int nx = entry.rx() + dir.getStepX();
                int ny = entry.ry() + dir.getStepY();
                int nz = entry.rz() + dir.getStepZ();
                if (selfSolid && nx >= 0 && nx < sizeX && ny >= 0 && ny < sizeY && nz >= 0 && nz < sizeZ) {
                    BlockState neighbor = grid[gridIndex(nx, ny, nz, sizeX, sizeZ)];
                    if (neighbor != null && neighbor.isSolidRender()) {
                        continue;
                    }
                }
                for (BlockStateModelPart part : parts) {
                    for (BakedQuad quad : part.getQuads(dir)) {
                        visibleQuads.add(quad);
                        maxTintIndex = Math.max(maxTintIndex, quad.materialInfo().tintIndex());
                    }
                }
            }

            for (BlockStateModelPart part : parts) {
                for (BakedQuad quad : part.getQuads(null)) {
                    visibleQuads.add(quad);
                    maxTintIndex = Math.max(maxTintIndex, quad.materialInfo().tintIndex());
                }
            }

            if (!visibleQuads.isEmpty()) {
                blocks.add(new BlockMesh(
                        entry.rx(),
                        entry.ry(),
                        entry.rz(),
                        state,
                        List.copyOf(visibleQuads),
                        maxTintIndex
                ));
            }
        }

        return new CachedHologramMesh(rSize, List.copyOf(blocks));
    }

    private static int gridIndex(int x, int y, int z, int sizeX, int sizeZ) {
        return (y * sizeZ + z) * sizeX + x;
    }

    public record BlockMesh(
            int relX,
            int relY,
            int relZ,
            BlockState rotatedState,
            List<BakedQuad> visibleQuads,
            int maxTintIndex
    ) {}

    public record CachedHologramMesh(Vec3i size, List<BlockMesh> blocks) {}
}
