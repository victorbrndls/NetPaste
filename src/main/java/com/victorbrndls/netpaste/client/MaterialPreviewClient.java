package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.network.MaterialPreviewRequestPayload;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

/**
 * Polls the server periodically while aiming a copied NetPaste hologram and caches the latest material breakdown.
 */
public final class MaterialPreviewClient {
    private static final int REFRESH_INTERVAL_TICKS = 20;
    private static final int AIM_CHANGE_DEBOUNCE_TICKS = 4;

    @Nullable
    private static MaterialPreviewResponsePayload latestResponse;
    private static boolean aiming;

    @Nullable
    private static CopiedStructure lastStructure;
    @Nullable
    private static Rotation lastRotation;
    @Nullable
    private static LinkedNetwork lastLinkedNetwork;
    @Nullable
    private static ResourceKey<Level> lastDimension;
    @Nullable
    private static BlockPos lastClickedPos;
    @Nullable
    private static Direction lastClickedFace;

    private static int ticksSinceLastRequest = REFRESH_INTERVAL_TICKS;
    private static int nextRequestId = 1;
    private static int lastReceivedRequestId = 0;

    private MaterialPreviewClient() {}

    public static void registerClientPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(MaterialPreviewResponsePayload.TYPE, MaterialPreviewClient::handleResponse);
    }

    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            reset();
            return;
        }

        NetPasteToolItem.ActiveStructure active = NetPasteToolItem.resolveActiveStructure(mc.player);
        if (active == null || NetPasteToolItem.isCreativeTool(active.toolStack())) {
            reset();
            return;
        }

        BlockHitResult hit = NetPasteToolItem.raycastBlock(mc.level, mc.player, 1.0F);
        if (hit.getType() != HitResult.Type.BLOCK) {
            aiming = false;
            ticksSinceLastRequest = Math.min(ticksSinceLastRequest + 1, REFRESH_INTERVAL_TICKS);
            return;
        }

        aiming = true;
        ticksSinceLastRequest++;

        CopiedStructure structure = active.structure();
        Rotation rotation = NetPasteToolItem.getRotation(active.sourceStack());
        LinkedNetwork linked = active.toolStack().get(ModDataComponents.LINKED_NETWORK);
        ResourceKey<Level> dimension = mc.level.dimension();
        BlockPos clickedPos = hit.getBlockPos().immutable();
        Direction clickedFace = hit.getDirection();

        boolean structureOrDimensionChanged = !Objects.equals(structure, lastStructure)
                || !Objects.equals(dimension, lastDimension);
        boolean majorChange = latestResponse == null
                || structureOrDimensionChanged
                || rotation != lastRotation
                || !Objects.equals(linked, lastLinkedNetwork);
        boolean aimChanged = !Objects.equals(clickedPos, lastClickedPos) || clickedFace != lastClickedFace;

        if (majorChange) {
            if (structureOrDimensionChanged) {
                latestResponse = null;
            }
            sendRequest(structure, rotation, linked, dimension, clickedPos, clickedFace);
        } else if (aimChanged && ticksSinceLastRequest >= AIM_CHANGE_DEBOUNCE_TICKS) {
            sendRequest(structure, rotation, linked, dimension, clickedPos, clickedFace);
        } else if (ticksSinceLastRequest >= REFRESH_INTERVAL_TICKS) {
            sendRequest(structure, rotation, linked, dimension, clickedPos, clickedFace);
        }
    }

    public static boolean shouldRender() {
        return aiming && latestResponse != null;
    }

    @Nullable
    public static MaterialPreviewResponsePayload getLatestResponse() {
        return latestResponse;
    }

    private static void handleResponse(MaterialPreviewResponsePayload payload, IPayloadContext context) {
        if (payload.requestId() < lastReceivedRequestId) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        NetPasteToolItem.ActiveStructure active = mc.player != null ? NetPasteToolItem.resolveActiveStructure(mc.player) : null;
        if (active == null || NetPasteToolItem.isCreativeTool(active.toolStack())) {
            return;
        }
        lastReceivedRequestId = payload.requestId();
        latestResponse = payload;
    }

    private static void sendRequest(
            CopiedStructure structure,
            Rotation rotation,
            @Nullable LinkedNetwork linked,
            ResourceKey<Level> dimension,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        lastStructure = structure;
        lastRotation = rotation;
        lastLinkedNetwork = linked;
        lastDimension = dimension;
        lastClickedPos = clickedPos;
        lastClickedFace = clickedFace;
        ticksSinceLastRequest = 0;

        int requestId = nextRequestId++;
        ClientPacketDistributor.sendToServer(new MaterialPreviewRequestPayload(requestId, clickedPos, clickedFace));
    }

    private static void reset() {
        latestResponse = null;
        aiming = false;
        lastStructure = null;
        lastRotation = null;
        lastLinkedNetwork = null;
        lastDimension = null;
        lastClickedPos = null;
        lastClickedFace = null;
        ticksSinceLastRequest = REFRESH_INTERVAL_TICKS;
    }
}
