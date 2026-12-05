package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.network.RotateStructurePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public final class NetPasteClientInput {
    private NetPasteClientInput() {}

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (ModKeyMappings.ROTATE.consumeClick()) {
            if (mc.player != null && mc.screen == null && hasActiveStructure(mc.player)) {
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
        if (deltaY == 0.0 || !hasActiveStructure(mc.player)) {
            return;
        }
        event.setCanceled(true);
        ClientPacketDistributor.sendToServer(new RotateStructurePayload(deltaY < 0.0));
    }

    private static boolean hasActiveStructure(Player player) {
        return NetPasteToolItem.resolveActiveStructure(player) != null;
    }
}
