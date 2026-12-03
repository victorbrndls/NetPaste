package com.victorbrndls.netpaste.compat.ae2;

import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.registry.ModItems;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.item.ItemStack;

/**
 * Registers Applied Energistics 2 network linking support when AE2 is loaded.
 */
public final class Ae2Integration {
    private Ae2Integration() {}

    public static void register() {
        StorageNetworkManager.register(new Ae2StorageBridge());
        GridLinkables.register(ModItems.NETPASTE_TOOL.get(), new LinkableHandler());
        NetPaste.LOGGER.info("Registered Applied Energistics 2 storage network integration");
    }

    private static final class LinkableHandler implements IGridLinkableHandler {
        @Override
        public boolean canLink(ItemStack stack) {
            return stack.is(ModItems.NETPASTE_TOOL.get());
        }

        @Override
        public void link(ItemStack itemStack, GlobalPos pos) {
            itemStack.set(ModDataComponents.LINKED_NETWORK.get(), new LinkedNetwork(NetworkProviderType.AE2, pos));
        }

        @Override
        public void unlink(ItemStack itemStack) {
            LinkedNetwork linked = itemStack.get(ModDataComponents.LINKED_NETWORK);
            if (linked != null && linked.type() == NetworkProviderType.AE2) {
                itemStack.remove(ModDataComponents.LINKED_NETWORK.get());
            }
        }
    }
}
