package com.victorbrndls.netpaste.network;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.paste.MaterialPreviewService;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Serverbound payload requesting a live material availability snapshot for the hologram currently aimed at.
 */
public record MaterialPreviewRequestPayload(
        int requestId,
        BlockPos clickedPos,
        Direction clickedFace
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MaterialPreviewRequestPayload> TYPE =
            new CustomPacketPayload.Type<>(NetPaste.id("material_preview_request"));

    public static final StreamCodec<ByteBuf, MaterialPreviewRequestPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            MaterialPreviewRequestPayload::requestId,
            BlockPos.STREAM_CODEC,
            MaterialPreviewRequestPayload::clickedPos,
            Direction.STREAM_CODEC,
            MaterialPreviewRequestPayload::clickedFace,
            MaterialPreviewRequestPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(MaterialPreviewRequestPayload payload, IPayloadContext context) {
        MaterialPreviewService.handleRequest(payload, context);
    }
}
