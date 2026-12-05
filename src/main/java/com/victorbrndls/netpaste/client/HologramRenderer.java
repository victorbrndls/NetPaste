package com.victorbrndls.netpaste.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ExtractLevelRenderStateEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;

/**
 * Extracts and submits the world-space hologram preview and copy-selection wireframe for the NetPaste Tool.
 */
public final class HologramRenderer {
    private static final ContextKey<HologramRenderState> RENDER_STATE_KEY =
            new ContextKey<>(NetPaste.id("hologram_preview"));

    private static final int VALID_BLOCK_TINT = 0x99C4EEFF;
    private static final int BLOCKED_BLOCK_TINT = 0xB0FF4D4D;
    private static final int BOX_VALID_COLOR = 0xCC33E6FF;
    private static final int BOX_INVALID_COLOR = 0xCCFF5544;

    private static final float BLOCK_INSET_SCALE = 0.996F;
    private static final float BLOCK_INSET_OFFSET = (1.0F - BLOCK_INSET_SCALE) * 0.5F;
    private static final float BOX_PADDING = 0.004F;

    private HologramRenderer() {}

    public static void onExtractLevelRenderState(ExtractLevelRenderStateEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }

        ItemStack tool = NetPasteToolItem.findHeldTool(mc.player);
        if (tool.isEmpty()) {
            return;
        }

        ClientLevel level = event.getLevel();
        NetPasteToolItem.ActiveStructure active = NetPasteToolItem.resolveActiveStructure(mc.player);
        GlobalPos start = active == null ? tool.get(ModDataComponents.SELECTION_START) : null;
        if (active == null && (start == null || !start.dimension().equals(level.dimension()))) {
            return;
        }

        float partialTick = event.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        BlockHitResult hit = NetPasteToolItem.raycastBlock(level, mc.player, partialTick);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return;
        }

        if (active != null) {
            extractPastePreview(event, mc, level, active.sourceStack(), active.structure(), hit);
        } else {
            extractSelectionBox(event, start.pos(), hit.getBlockPos());
        }
    }

    private static void extractPastePreview(
            ExtractLevelRenderStateEvent event,
            Minecraft mc,
            ClientLevel level,
            ItemStack tool,
            CopiedStructure structure,
            BlockHitResult hit
    ) {
        Rotation rotation = NetPasteToolItem.getRotation(tool);
        BlockPos origin = structure.computePasteOrigin(hit.getBlockPos(), hit.getDirection(), rotation);
        Vec3i size = structure.rotatedSize(rotation);

        AABB bounds = AABB.encapsulatingFullBlocks(
                origin,
                origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1)
        );
        if (!event.getFrustum().isVisible(bounds)) {
            return;
        }

        HologramMeshCache.CachedHologramMesh mesh = HologramMeshCache.getOrBuild(
                structure,
                rotation,
                mc.getModelManager().getBlockStateModelSet()
        );

        int count = mesh.blocks().size();
        boolean[] blocked = new boolean[count];
        int[][] blockTints = new int[count][];
        boolean anyBlocked = false;
        BlockColors blockColors = mc.getBlockColors();
        BlockPos.MutableBlockPos mutablePos = new BlockPos.MutableBlockPos();

        for (int i = 0; i < count; i++) {
            HologramMeshCache.BlockMesh block = mesh.blocks().get(i);
            mutablePos.set(origin.getX() + block.relX(), origin.getY() + block.relY(), origin.getZ() + block.relZ());

            boolean isBlocked = isPositionBlocked(level, mutablePos);
            blocked[i] = isBlocked;
            anyBlocked |= isBlocked;

            if (!isBlocked && block.maxTintIndex() >= 0) {
                int[] tints = new int[block.maxTintIndex() + 1];
                for (int layer = 0; layer < tints.length; layer++) {
                    BlockTintSource source = blockColors.getTintSource(block.rotatedState(), layer);
                    tints[layer] = source != null
                            ? ARGB.opaque(source.colorInWorld(block.rotatedState(), level, mutablePos))
                            : -1;
                }
                blockTints[i] = tints;
            }
        }

        if (!anyBlocked && count < structure.blockCount()) {
            for (CopiedStructure.BlockEntry entry : structure.blocks()) {
                mutablePos.set(
                        origin.getX() + structure.rotatedX(entry.x(), entry.z(), rotation),
                        origin.getY() + entry.y(),
                        origin.getZ() + structure.rotatedZ(entry.x(), entry.z(), rotation)
                );
                if (isPositionBlocked(level, mutablePos)) {
                    anyBlocked = true;
                    break;
                }
            }
        }

        event.getRenderState().setRenderData(
                RENDER_STATE_KEY,
                new PastePreviewState(origin, size, mesh, blocked, anyBlocked, blockTints)
        );
    }

    private static void extractSelectionBox(ExtractLevelRenderStateEvent event, BlockPos corner1, BlockPos corner2) {
        int minX = Math.min(corner1.getX(), corner2.getX());
        int minY = Math.min(corner1.getY(), corner2.getY());
        int minZ = Math.min(corner1.getZ(), corner2.getZ());
        int maxX = Math.max(corner1.getX(), corner2.getX());
        int maxY = Math.max(corner1.getY(), corner2.getY());
        int maxZ = Math.max(corner1.getZ(), corner2.getZ());

        BlockPos minPos = new BlockPos(minX, minY, minZ);
        BlockPos maxPos = new BlockPos(maxX, maxY, maxZ);
        if (!event.getFrustum().isVisible(AABB.encapsulatingFullBlocks(minPos, maxPos))) {
            return;
        }

        int dx = maxX - minX + 1;
        int dy = maxY - minY + 1;
        int dz = maxZ - minZ + 1;
        long volume = (long) dx * dy * dz;
        boolean validSize = dx <= NetPasteToolItem.MAX_AXIS_SIZE
                && dy <= NetPasteToolItem.MAX_AXIS_SIZE
                && dz <= NetPasteToolItem.MAX_AXIS_SIZE
                && volume <= NetPasteToolItem.MAX_VOLUME;

        event.getRenderState().setRenderData(
                RENDER_STATE_KEY,
                new SelectionBoxState(minPos, new Vec3i(dx, dy, dz), validSize)
        );
    }

    private static boolean isPositionBlocked(ClientLevel level, BlockPos pos) {
        return !level.isInWorldBounds(pos) || !level.getBlockState(pos).canBeReplaced();
    }

    public static void onSubmitCustomGeometry(SubmitCustomGeometryEvent event) {
        HologramRenderState state = event.getLevelRenderState().getRenderData(RENDER_STATE_KEY);
        if (state == null) {
            return;
        }

        Vec3 camPos = event.getLevelRenderState().cameraRenderState.pos;
        PoseStack poseStack = event.getPoseStack();
        SubmitNodeCollector collector = event.getSubmitNodeCollector();

        switch (state) {
            case PastePreviewState paste -> submitPastePreview(poseStack, collector, camPos, paste);
            case SelectionBoxState sel -> submitSelectionBox(poseStack, collector, camPos, sel);
        }
    }

    private static void submitPastePreview(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            Vec3 camPos,
            PastePreviewState paste
    ) {
        poseStack.pushPose();
        poseStack.translate(
                paste.origin().getX() - camPos.x,
                paste.origin().getY() - camPos.y,
                paste.origin().getZ() - camPos.z
        );

        collector.submitCustomGeometry(poseStack, RenderTypes.translucentMovingBlock(), (basePose, buffer) -> {
            PoseStack.Pose blockPose = basePose.copy();
            QuadInstance quadInstance = new QuadInstance();
            quadInstance.setLightCoords(LightCoordsUtil.FULL_BRIGHT);
            quadInstance.setOverlayCoords(OverlayTexture.NO_OVERLAY);

            List<HologramMeshCache.BlockMesh> blocks = paste.mesh().blocks();
            boolean[] blocked = paste.blocked();
            int[][] blockTints = paste.blockTints();

            for (int i = 0; i < blocks.size(); i++) {
                HologramMeshCache.BlockMesh block = blocks.get(i);
                blockPose.set(basePose);
                blockPose.translate(
                        block.relX() + BLOCK_INSET_OFFSET,
                        block.relY() + BLOCK_INSET_OFFSET,
                        block.relZ() + BLOCK_INSET_OFFSET
                );
                blockPose.scale(BLOCK_INSET_SCALE, BLOCK_INSET_SCALE, BLOCK_INSET_SCALE);

                int baseTint = blocked[i] ? BLOCKED_BLOCK_TINT : VALID_BLOCK_TINT;
                int[] tints = blockTints[i];

                for (BakedQuad quad : block.visibleQuads()) {
                    int tintIndex = quad.materialInfo().tintIndex();
                    int color = (tints != null && tintIndex >= 0 && tintIndex < tints.length)
                            ? ARGB.multiply(baseTint, tints[tintIndex])
                            : baseTint;
                    quadInstance.setColor(color);
                    buffer.putBakedQuad(blockPose, quad, quadInstance);
                }
            }
        });

        int boxColor = paste.anyBlocked() ? BOX_INVALID_COLOR : BOX_VALID_COLOR;
        Vec3i size = paste.size();
        collector.submitCustomGeometry(poseStack, RenderTypes.linesTranslucent(), (pose, buffer) -> drawBoxLines(
                pose,
                buffer,
                -BOX_PADDING,
                -BOX_PADDING,
                -BOX_PADDING,
                size.getX() + BOX_PADDING,
                size.getY() + BOX_PADDING,
                size.getZ() + BOX_PADDING,
                boxColor,
                2.0F
        ));

        poseStack.popPose();
    }

    private static void submitSelectionBox(
            PoseStack poseStack,
            SubmitNodeCollector collector,
            Vec3 camPos,
            SelectionBoxState sel
    ) {
        poseStack.pushPose();
        poseStack.translate(
                sel.minPos().getX() - camPos.x,
                sel.minPos().getY() - camPos.y,
                sel.minPos().getZ() - camPos.z
        );

        int boxColor = sel.validSize() ? BOX_VALID_COLOR : BOX_INVALID_COLOR;
        Vec3i size = sel.size();
        collector.submitCustomGeometry(poseStack, RenderTypes.linesTranslucent(), (pose, buffer) -> drawBoxLines(
                pose,
                buffer,
                -BOX_PADDING,
                -BOX_PADDING,
                -BOX_PADDING,
                size.getX() + BOX_PADDING,
                size.getY() + BOX_PADDING,
                size.getZ() + BOX_PADDING,
                boxColor,
                2.5F
        ));

        poseStack.popPose();
    }

    private static void drawBoxLines(
            PoseStack.Pose pose,
            VertexConsumer buffer,
            float minX,
            float minY,
            float minZ,
            float maxX,
            float maxY,
            float maxZ,
            int color,
            float lineWidth
    ) {
        // Bottom rectangle
        drawLine(pose, buffer, minX, minY, minZ, maxX, minY, minZ, 1, 0, 0, color, lineWidth);
        drawLine(pose, buffer, maxX, minY, minZ, maxX, minY, maxZ, 0, 0, 1, color, lineWidth);
        drawLine(pose, buffer, maxX, minY, maxZ, minX, minY, maxZ, -1, 0, 0, color, lineWidth);
        drawLine(pose, buffer, minX, minY, maxZ, minX, minY, minZ, 0, 0, -1, color, lineWidth);

        // Top rectangle
        drawLine(pose, buffer, minX, maxY, minZ, maxX, maxY, minZ, 1, 0, 0, color, lineWidth);
        drawLine(pose, buffer, maxX, maxY, minZ, maxX, maxY, maxZ, 0, 0, 1, color, lineWidth);
        drawLine(pose, buffer, maxX, maxY, maxZ, minX, maxY, maxZ, -1, 0, 0, color, lineWidth);
        drawLine(pose, buffer, minX, maxY, maxZ, minX, maxY, minZ, 0, 0, -1, color, lineWidth);

        // Vertical pillars
        drawLine(pose, buffer, minX, minY, minZ, minX, maxY, minZ, 0, 1, 0, color, lineWidth);
        drawLine(pose, buffer, maxX, minY, minZ, maxX, maxY, minZ, 0, 1, 0, color, lineWidth);
        drawLine(pose, buffer, maxX, minY, maxZ, maxX, maxY, maxZ, 0, 1, 0, color, lineWidth);
        drawLine(pose, buffer, minX, minY, maxZ, minX, maxY, maxZ, 0, 1, 0, color, lineWidth);
    }

    private static void drawLine(
            PoseStack.Pose pose,
            VertexConsumer buffer,
            float x1,
            float y1,
            float z1,
            float x2,
            float y2,
            float z2,
            float nx,
            float ny,
            float nz,
            int color,
            float lineWidth
    ) {
        buffer.addVertex(pose, x1, y1, z1).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(lineWidth);
        buffer.addVertex(pose, x2, y2, z2).setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(lineWidth);
    }

    private sealed interface HologramRenderState permits PastePreviewState, SelectionBoxState {}

    private record PastePreviewState(
            BlockPos origin,
            Vec3i size,
            HologramMeshCache.CachedHologramMesh mesh,
            boolean[] blocked,
            boolean anyBlocked,
            int[][] blockTints
    ) implements HologramRenderState {}

    private record SelectionBoxState(
            BlockPos minPos,
            Vec3i size,
            boolean validSize
    ) implements HologramRenderState {}
}
