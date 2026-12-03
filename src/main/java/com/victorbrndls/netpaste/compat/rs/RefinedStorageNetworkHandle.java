package com.victorbrndls.netpaste.compat.rs;

import com.refinedmods.refinedstorage.api.core.Action;
import com.refinedmods.refinedstorage.api.network.Network;
import com.refinedmods.refinedstorage.api.network.energy.EnergyNetworkComponent;
import com.refinedmods.refinedstorage.api.network.storage.StorageNetworkComponent;
import com.refinedmods.refinedstorage.common.api.RefinedStorageApi;
import com.refinedmods.refinedstorage.common.api.storage.PlayerActor;
import com.refinedmods.refinedstorage.common.support.resource.ItemResource;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkHandle;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Live handle to a Refined Storage network.
 */
public record RefinedStorageNetworkHandle(Network network, GlobalPos anchorPos) implements StorageNetworkHandle {
    @Override
    public NetworkProviderType type() {
        return NetworkProviderType.REFINED_STORAGE;
    }

    @Override
    public long extractItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR) {
            return 0;
        }
        if (RefinedStorageApi.INSTANCE.isEnergyRequired()
                && network.getComponent(EnergyNetworkComponent.class).getStored() <= 0) {
            return 0;
        }
        StorageNetworkComponent storage = network.getComponent(StorageNetworkComponent.class);
        return storage.extract(
                new ItemResource(item),
                amount,
                simulate ? Action.SIMULATE : Action.EXECUTE,
                new PlayerActor(player)
        );
    }

    @Override
    public long insertItem(Item item, long amount, ServerPlayer player, boolean simulate) {
        if (amount <= 0 || item == Items.AIR) {
            return 0;
        }
        StorageNetworkComponent storage = network.getComponent(StorageNetworkComponent.class);
        return storage.insert(
                new ItemResource(item),
                amount,
                simulate ? Action.SIMULATE : Action.EXECUTE,
                new PlayerActor(player)
        );
    }
}
