package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.NetPaste;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

@Mod(value = NetPaste.MOD_ID, dist = Dist.CLIENT)
public class NetPasteClient {
    public NetPasteClient(IEventBus modEventBus) {
        modEventBus.addListener(ModKeyMappings::register);
        modEventBus.addListener(MaterialPreviewHud::registerGuiLayers);
        modEventBus.addListener(MaterialPreviewClient::registerClientPayloadHandlers);
        modEventBus.addListener(CraftCompleteToast::registerClientPayloadHandlers);

        NeoForge.EVENT_BUS.addListener(NetPasteClientInput::onClientTick);
        NeoForge.EVENT_BUS.addListener(NetPasteClientInput::onMouseScroll);
        NeoForge.EVENT_BUS.addListener(MaterialPreviewClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(MaterialPreviewClient::onClientLogout);
        NeoForge.EVENT_BUS.addListener(HologramRenderer::onExtractLevelRenderState);
        NeoForge.EVENT_BUS.addListener(HologramRenderer::onSubmitCustomGeometry);
    }
}
