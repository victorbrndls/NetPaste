package com.victorbrndls.netpaste.storage;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.ByIdMap;
import net.minecraft.util.StringRepresentable;

/**
 * Supported external storage network providers that the NetPaste Tool can link to.
 */
public enum NetworkProviderType implements StringRepresentable {
    AE2("ae2", "network.netpaste.provider.ae2"),
    REFINED_STORAGE("refinedstorage", "network.netpaste.provider.refinedstorage");

    public static final Codec<NetworkProviderType> CODEC = StringRepresentable.fromEnum(NetworkProviderType::values);
    public static final StreamCodec<ByteBuf, NetworkProviderType> STREAM_CODEC = ByteBufCodecs.idMapper(
            ByIdMap.continuous(Enum::ordinal, values(), ByIdMap.OutOfBoundsStrategy.ZERO),
            Enum::ordinal
    );

    private final String serializedName;
    private final String translationKey;

    NetworkProviderType(String serializedName, String translationKey) {
        this.serializedName = serializedName;
        this.translationKey = translationKey;
    }

    @Override
    public String getSerializedName() {
        return serializedName;
    }

    public Component displayName() {
        return Component.translatable(translationKey);
    }
}
