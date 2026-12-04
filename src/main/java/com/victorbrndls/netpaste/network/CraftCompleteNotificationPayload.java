package com.victorbrndls.netpaste.network;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Clientbound payload notifying the player that tracked NetPaste autocrafting jobs have finished.
 */
public record CraftCompleteNotificationPayload(
        boolean readyToPaste,
        int missingTypes,
        NetworkProviderType providerType
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<CraftCompleteNotificationPayload> TYPE =
            new CustomPacketPayload.Type<>(NetPaste.id("craft_complete_notification"));

    public static final StreamCodec<ByteBuf, CraftCompleteNotificationPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            CraftCompleteNotificationPayload::readyToPaste,
            ByteBufCodecs.VAR_INT,
            CraftCompleteNotificationPayload::missingTypes,
            NetworkProviderType.STREAM_CODEC,
            CraftCompleteNotificationPayload::providerType,
            CraftCompleteNotificationPayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
