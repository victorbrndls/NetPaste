package com.victorbrndls.netpaste.network;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.Item;

/**
 * Clientbound payload containing a sorted material availability and autocrafting breakdown for the pre-paste HUD.
 */
public record MaterialPreviewResponsePayload(
        int requestId,
        int placeableBlocks,
        int skippedBlocks,
        Optional<NetworkProviderType> providerType,
        Optional<NetworkAccessResult.FailureReason> networkFailure,
        boolean hasAutocraftPermission,
        Summary summary,
        List<MaterialEntry> entries
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<MaterialPreviewResponsePayload> TYPE =
            new CustomPacketPayload.Type<>(NetPaste.id("material_preview_response"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MaterialPreviewResponsePayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT,
                    MaterialPreviewResponsePayload::requestId,
                    ByteBufCodecs.VAR_INT,
                    MaterialPreviewResponsePayload::placeableBlocks,
                    ByteBufCodecs.VAR_INT,
                    MaterialPreviewResponsePayload::skippedBlocks,
                    ByteBufCodecs.optional(NetworkProviderType.STREAM_CODEC),
                    MaterialPreviewResponsePayload::providerType,
                    ByteBufCodecs.optional(NetworkAccessResult.FailureReason.STREAM_CODEC),
                    MaterialPreviewResponsePayload::networkFailure,
                    ByteBufCodecs.BOOL,
                    MaterialPreviewResponsePayload::hasAutocraftPermission,
                    Summary.STREAM_CODEC,
                    MaterialPreviewResponsePayload::summary,
                    MaterialEntry.STREAM_CODEC.apply(ByteBufCodecs.list()),
                    MaterialPreviewResponsePayload::entries,
                    MaterialPreviewResponsePayload::new
            );

    public MaterialPreviewResponsePayload {
        entries = List.copyOf(entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Summary(
            int totalItemTypes,
            int readyItemTypes,
            int craftingItemTypes,
            int autocraftableItemTypes,
            int missingItemTypes
    ) {
        public static final StreamCodec<ByteBuf, Summary> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Summary::totalItemTypes,
                ByteBufCodecs.VAR_INT,
                Summary::readyItemTypes,
                ByteBufCodecs.VAR_INT,
                Summary::craftingItemTypes,
                ByteBufCodecs.VAR_INT,
                Summary::autocraftableItemTypes,
                ByteBufCodecs.VAR_INT,
                Summary::missingItemTypes,
                Summary::new
        );
    }

    public record MaterialEntry(
            Item item,
            int required,
            int available,
            int crafting,
            int autocraftable
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, MaterialEntry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.registry(Registries.ITEM),
                MaterialEntry::item,
                ByteBufCodecs.VAR_INT,
                MaterialEntry::required,
                ByteBufCodecs.VAR_INT,
                MaterialEntry::available,
                ByteBufCodecs.VAR_INT,
                MaterialEntry::crafting,
                ByteBufCodecs.VAR_INT,
                MaterialEntry::autocraftable,
                MaterialEntry::new
        );

        public int unavailable() {
            return Math.max(0, required - available - crafting - autocraftable);
        }
    }
}
