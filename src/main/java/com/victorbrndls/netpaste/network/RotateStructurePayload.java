package com.victorbrndls.netpaste.network;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.paste.MaterialPreviewService;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Serverbound payload sent when the player rotates a copied structure on the NetPaste Tool.
 */
public record RotateStructurePayload(boolean counterClockwise) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<RotateStructurePayload> TYPE =
            new CustomPacketPayload.Type<>(NetPaste.id("rotate_structure"));

    public static final StreamCodec<ByteBuf, RotateStructurePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            RotateStructurePayload::counterClockwise,
            RotateStructurePayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleServer(RotateStructurePayload payload, IPayloadContext context) {
        Player player = context.player();
        ItemStack stack = NetPasteToolItem.findHeldTool(player);
        if (stack.isEmpty() || stack.get(ModDataComponents.COPIED_STRUCTURE) == null) {
            return;
        }

        Rotation delta = payload.counterClockwise() ? Rotation.COUNTERCLOCKWISE_90 : Rotation.CLOCKWISE_90;
        Rotation next = NetPasteToolItem.getRotation(stack).getRotated(delta);
        if (next == Rotation.NONE) {
            stack.remove(ModDataComponents.PASTE_ROTATION.get());
        } else {
            stack.set(ModDataComponents.PASTE_ROTATION.get(), next);
        }

        MaterialPreviewService.clearPlayerCooldown(player.getUUID());

        player.sendOverlayMessage(Component.translatable(
                "message.netpaste.rotated",
                NetPasteToolItem.rotationDegrees(next)
        ).withStyle(ChatFormatting.AQUA));

        player.level().playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.UI_BUTTON_CLICK.value(),
                SoundSource.PLAYERS,
                0.35F,
                payload.counterClockwise() ? 0.9F : 1.1F
        );
    }
}
