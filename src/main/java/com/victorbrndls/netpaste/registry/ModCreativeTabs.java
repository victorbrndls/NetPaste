package com.victorbrndls.netpaste.registry;

import com.victorbrndls.netpaste.NetPaste;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, NetPaste.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NETPASTE_TAB =
            CREATIVE_MODE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup." + NetPaste.MOD_ID + ".main"))
                    .icon(() -> new ItemStack(ModItems.NETPASTE_TOOL.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.NETPASTE_TOOL.get());
                        output.accept(ModItems.CREATIVE_NETPASTE_TOOL.get());
                        output.accept(ModItems.SCHEMATIC.get());
                    })
                    .build());

    private ModCreativeTabs() {}

    public static void register(IEventBus modEventBus) {
        CREATIVE_MODE_TABS.register(modEventBus);
    }
}
