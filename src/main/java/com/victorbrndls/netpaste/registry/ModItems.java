package com.victorbrndls.netpaste.registry;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(NetPaste.MOD_ID);

    public static final DeferredItem<NetPasteToolItem> NETPASTE_TOOL = ITEMS.registerItem(
            "netpaste_tool",
            properties -> new NetPasteToolItem(properties.stacksTo(1))
    );

    private ModItems() {}

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
