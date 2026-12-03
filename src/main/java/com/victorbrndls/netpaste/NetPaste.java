package com.victorbrndls.netpaste;

import com.mojang.logging.LogUtils;
import com.victorbrndls.netpaste.network.ModNetworking;
import com.victorbrndls.netpaste.registry.ModCreativeTabs;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.registry.ModItems;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(NetPaste.MOD_ID)
public class NetPaste {
    public static final String MOD_ID = "netpaste";
    public static final Logger LOGGER = LogUtils.getLogger();

    public NetPaste(IEventBus modEventBus, ModContainer modContainer) {
        ModDataComponents.register(modEventBus);
        ModItems.register(modEventBus);
        ModCreativeTabs.register(modEventBus);
        ModNetworking.register(modEventBus);
        modEventBus.addListener(StorageNetworkManager::init);
        LOGGER.info("NetPaste initialized");
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
