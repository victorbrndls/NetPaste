package com.victorbrndls.netpaste.registry;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.item.NetPasteToolItem;
import com.victorbrndls.netpaste.item.SchematicItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(NetPaste.MOD_ID);

    public static final DeferredItem<NetPasteToolItem> NETPASTE_TOOL = ITEMS.registerItem(
            "netpaste_tool",
            properties -> new NetPasteToolItem(properties.stacksTo(1))
    );

    public static final DeferredItem<SchematicItem> SCHEMATIC = ITEMS.registerItem(
            "schematic",
            properties -> new SchematicItem(properties.stacksTo(SchematicItem.EMPTY_MAX_STACK_SIZE))
    );

    private ModItems() {}

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
