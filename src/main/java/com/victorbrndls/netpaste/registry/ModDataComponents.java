package com.victorbrndls.netpaste.registry;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Rotation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModDataComponents {
    public static final DeferredRegister<DataComponentType<?>> DATA_COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, NetPaste.MOD_ID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<GlobalPos>> SELECTION_START =
            DATA_COMPONENTS.register("selection_start", () -> DataComponentType.<GlobalPos>builder()
                    .persistent(GlobalPos.CODEC)
                    .networkSynchronized(GlobalPos.STREAM_CODEC)
                    .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CopiedStructure>> COPIED_STRUCTURE =
            DATA_COMPONENTS.register("copied_structure", () -> DataComponentType.<CopiedStructure>builder()
                    .persistent(CopiedStructure.CODEC)
                    .networkSynchronized(CopiedStructure.STREAM_CODEC)
                    .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Rotation>> PASTE_ROTATION =
            DATA_COMPONENTS.register("paste_rotation", () -> DataComponentType.<Rotation>builder()
                    .persistent(Rotation.CODEC)
                    .networkSynchronized(Rotation.STREAM_CODEC)
                    .build());

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<LinkedNetwork>> LINKED_NETWORK =
            DATA_COMPONENTS.register("linked_network", () -> DataComponentType.<LinkedNetwork>builder()
                    .persistent(LinkedNetwork.CODEC)
                    .networkSynchronized(LinkedNetwork.STREAM_CODEC)
                    .build());

    private ModDataComponents() {}

    public static void register(IEventBus modEventBus) {
        DATA_COMPONENTS.register(modEventBus);
    }
}
