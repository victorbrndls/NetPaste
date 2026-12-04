package com.victorbrndls.netpaste.storage;

import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;

/**
 * Validated live handle to a linked storage network.
 */
public interface StorageNetworkHandle {
    NetworkProviderType type();

    GlobalPos anchorPos();

    /**
     * Extracts up to {@code amount} plain items matching {@code item} (default data components).
     *
     * @return the actual number of items extracted (or extractable when {@code simulate} is true)
     */
    long extractItem(Item item, long amount, ServerPlayer player, boolean simulate);

    /**
     * Inserts up to {@code amount} plain items matching {@code item} into the network.
     *
     * @return the actual number of items accepted (or acceptable when {@code simulate} is true)
     */
    long insertItem(Item item, long amount, ServerPlayer player, boolean simulate);

    /**
     * Returns whether {@code player} is permitted to start autocrafting jobs on this network.
     */
    boolean hasAutocraftingPermission(ServerPlayer player);

    /**
     * Returns whether this network has at least one pattern outputting {@code item}.
     */
    boolean isCraftable(Item item);

    /**
     * Returns the total amount of {@code item} currently being crafted as top-level active jobs/tasks.
     */
    long getCurrentlyCraftingAmount(Item item);

    /**
     * Returns opaque job tokens for currently running top-level jobs crafting {@code item}.
     */
    List<Object> getActiveJobTokens(Item item);

    /**
     * Polls whether a previously returned tracked job token is still running, completed, or cancelled.
     */
    CraftJobState getCraftJobState(Object jobToken);

    /**
     * Returns whether the network currently has capacity to start a job requiring at least {@code minBytes}.
     */
    boolean hasIdleCraftingCapacity(ServerPlayer player, long minBytes);

    /**
     * Returns whether a recently started craft identified by {@code settleToken} has not yet extracted its
     * initial ingredients from network storage.
     */
    boolean isCraftSettling(Object settleToken);

    /**
     * Begins asynchronously calculating a crafting plan for {@code amount} of {@code item}.
     */
    PendingCraftCalculation beginCraftCalculation(ServerLevel level, ServerPlayer player, Item item, long amount);
}
