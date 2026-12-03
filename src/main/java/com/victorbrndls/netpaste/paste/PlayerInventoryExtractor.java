package com.victorbrndls.netpaste.paste;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Queries, extracts, and refunds plain items in a player's main inventory, hotbar, and offhand.
 */
public final class PlayerInventoryExtractor {
    private PlayerInventoryExtractor() {}

    /**
     * Counts how many plain items matching {@code item} (default data components) exist in the player's inventory.
     */
    public static int countAvailable(ServerPlayer player, Item item) {
        if (item == Items.AIR) {
            return 0;
        }
        Inventory inv = player.getInventory();
        int total = 0;
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (matchesPlainItem(stack, item)) {
                total += stack.getCount();
            }
        }
        ItemStack offhand = inv.getItem(Inventory.SLOT_OFFHAND);
        if (matchesPlainItem(offhand, item)) {
            total += offhand.getCount();
        }
        return total;
    }

    /**
     * Extracts up to {@code amount} plain items matching {@code item} from the player's inventory.
     *
     * @return the actual number of items extracted
     */
    public static int extract(ServerPlayer player, Item item, int amount) {
        if (amount <= 0 || item == Items.AIR) {
            return 0;
        }
        Inventory inv = player.getInventory();
        int remaining = amount;

        for (int slot = 0; slot < Inventory.INVENTORY_SIZE && remaining > 0; slot++) {
            remaining -= extractFromSlot(inv, slot, item, remaining);
        }
        if (remaining > 0) {
            remaining -= extractFromSlot(inv, Inventory.SLOT_OFFHAND, item, remaining);
        }

        int extracted = amount - remaining;
        if (extracted > 0) {
            inv.setChanged();
        }
        return extracted;
    }

    /**
     * Returns {@code amount} plain items to the player's inventory, dropping any overflow at their feet.
     */
    public static void giveOrDrop(ServerPlayer player, Item item, int amount) {
        if (amount <= 0 || item == Items.AIR) {
            return;
        }
        int maxStack = Math.max(1, item.getDefaultMaxStackSize());
        int remaining = amount;
        while (remaining > 0) {
            int batch = Math.min(remaining, maxStack);
            player.getInventory().placeItemBackInInventory(new ItemStack(item, batch));
            remaining -= batch;
        }
    }

    /**
     * Marks inventory dirty and synchronizes container changes to the client.
     */
    public static void syncInventory(ServerPlayer player) {
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    private static int extractFromSlot(Inventory inv, int slot, Item item, int maxTake) {
        ItemStack stack = inv.getItem(slot);
        if (!matchesPlainItem(stack, item)) {
            return 0;
        }
        int take = Math.min(maxTake, stack.getCount());
        stack.shrink(take);
        if (stack.isEmpty()) {
            inv.setItem(slot, ItemStack.EMPTY);
        }
        return take;
    }

    private static boolean matchesPlainItem(ItemStack stack, Item item) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, item.getDefaultInstance());
    }
}
