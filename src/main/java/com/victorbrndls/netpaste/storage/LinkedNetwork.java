package com.victorbrndls.netpaste.storage;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.StreamCodec;

/**
 * Persistent reference stored on a NetPaste Tool pointing to a bound storage network anchor block.
 */
public record LinkedNetwork(NetworkProviderType type, GlobalPos pos) {
    public static final Codec<LinkedNetwork> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            NetworkProviderType.CODEC.fieldOf("type").forGetter(LinkedNetwork::type),
            GlobalPos.CODEC.fieldOf("pos").forGetter(LinkedNetwork::pos)
    ).apply(instance, LinkedNetwork::new));

    public static final StreamCodec<ByteBuf, LinkedNetwork> STREAM_CODEC = StreamCodec.composite(
            NetworkProviderType.STREAM_CODEC, LinkedNetwork::type,
            GlobalPos.STREAM_CODEC, LinkedNetwork::pos,
            LinkedNetwork::new
    );
}
