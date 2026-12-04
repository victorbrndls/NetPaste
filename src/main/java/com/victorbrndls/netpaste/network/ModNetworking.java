package com.victorbrndls.netpaste.network;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetworking {
    private ModNetworking() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ModNetworking::onRegisterPayloadHandlers);
    }

    private static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(
                RotateStructurePayload.TYPE,
                RotateStructurePayload.STREAM_CODEC,
                RotateStructurePayload::handleServer
        );
        registrar.playToServer(
                MaterialPreviewRequestPayload.TYPE,
                MaterialPreviewRequestPayload.STREAM_CODEC,
                MaterialPreviewRequestPayload::handleServer
        );
        registrar.playToClient(
                MaterialPreviewResponsePayload.TYPE,
                MaterialPreviewResponsePayload.STREAM_CODEC
        );
        registrar.playToClient(
                CraftCompleteNotificationPayload.TYPE,
                CraftCompleteNotificationPayload.STREAM_CODEC
        );
    }
}
