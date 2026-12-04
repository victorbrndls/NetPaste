package com.victorbrndls.netpaste.storage;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;

/**
 * Outcome of resolving a linked storage network for a player.
 */
public sealed interface NetworkAccessResult permits NetworkAccessResult.Connected, NetworkAccessResult.Failed {
    default boolean isConnected() {
        return this instanceof Connected;
    }

    record Connected(StorageNetworkHandle handle) implements NetworkAccessResult {}

    record Failed(FailureReason reason) implements NetworkAccessResult {}

    enum FailureReason {
        NOT_LINKED("message.netpaste.network.not_linked"),
        MOD_NOT_LOADED("message.netpaste.network.mod_not_loaded"),
        DIMENSION_MISSING("message.netpaste.network.dimension_missing"),
        CHUNK_UNLOADED("message.netpaste.network.chunk_unloaded"),
        NODE_MISSING("message.netpaste.network.node_missing"),
        NETWORK_OFFLINE("message.netpaste.network.offline"),
        OUT_OF_RANGE("message.netpaste.network.out_of_range"),
        NO_PERMISSION("message.netpaste.network.no_permission");

        public static final StreamCodec<ByteBuf, FailureReason> STREAM_CODEC = ByteBufCodecs.idMapper(
                ByIdMap.continuous(Enum::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO),
                Enum::ordinal
        );

        private final String translationKey;

        FailureReason(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return translationKey;
        }

        public Component message() {
            return Component.translatable(translationKey);
        }
    }
}
