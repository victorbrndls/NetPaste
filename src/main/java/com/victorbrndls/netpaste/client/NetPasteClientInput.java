package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.network.RotateStructurePayload;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public final class NetPasteClientInput {
    private NetPasteClientInput() {}

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (ModKeyMappings.ROTATE.consumeClick()) {
            if (mc.player != null && mc.screen == null && hasCopiedTool(mc.player)) {
                ClientPacketDistributor.sendToServer(new RotateStructurePayload(mc.hasShiftDown()));
            }
        }
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !mc.hasShiftDown()) {
            return;
        }
        double deltaY = event.getScrollDeltaY();
        if (deltaY == 0.0 || !hasCopiedTool(mc.player)) {
            return;
        }
        event.setCanceled(true);
        ClientPacketDistributor.sendToServer(new RotateStructurePayload(deltaY < 0.0));
    }

    private static boolean hasCopiedTool(Player player) {
        ItemStack stack = NetPasteToolItem.findHeldTool(player);
        return !stack.isEmpty() && stack.get(ModDataComponents.COPIED_STRUCTURE) != null;
    }
}
