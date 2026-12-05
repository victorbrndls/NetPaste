package com.victorbrndls.netpaste.item;

import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.paste.MaterialPreviewService;
import com.victorbrndls.netpaste.paste.StructurePaster;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.registry.ModItems;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Physical blueprint item capable of storing a {@link CopiedStructure} and preview {@link Rotation}.
 */
public class SchematicItem extends Item {
    public static final int EMPTY_MAX_STACK_SIZE = 16;

    public SchematicItem(Properties properties) {
        super(properties);
    }

    public static boolean hasStructure(ItemStack stack) {
        return stack.get(ModDataComponents.COPIED_STRUCTURE) != null;
    }

    public static boolean isEmptySchematic(ItemStack stack) {
        return stack.is(ModItems.SCHEMATIC) && !hasStructure(stack);
    }

    public static boolean isFilledSchematic(ItemStack stack) {
        return stack.is(ModItems.SCHEMATIC) && hasStructure(stack);
    }

    public static void writeStructure(ItemStack target, CopiedStructure structure, Rotation rotation) {
        target.set(ModDataComponents.COPIED_STRUCTURE.get(), structure);
        if (rotation == Rotation.NONE) {
            target.remove(ModDataComponents.PASTE_ROTATION.get());
        } else {
            target.set(ModDataComponents.PASTE_ROTATION.get(), rotation);
        }
        target.set(DataComponents.MAX_STACK_SIZE, 1);
    }

    public static ItemStack createFilled(ItemStack templateStack, CopiedStructure structure, Rotation rotation) {
        ItemStack filled = templateStack.copyWithCount(1);
        writeStructure(filled, structure, rotation);
        return filled;
    }

    public static void clearStructure(ItemStack stack) {
        stack.remove(ModDataComponents.COPIED_STRUCTURE.get());
        stack.remove(ModDataComponents.PASTE_ROTATION.get());
        stack.set(DataComponents.MAX_STACK_SIZE, stack.getItem().getDefaultMaxStackSize());
    }

    public static void saveIntoSchematic(
            Player player,
            ItemStack schematicStack,
            CopiedStructure structure,
            Rotation rotation
    ) {
        if (schematicStack.getCount() == 1) {
            writeStructure(schematicStack, structure, rotation);
            return;
        }
        ItemStack filled = createFilled(schematicStack, structure, rotation);
        schematicStack.shrink(1);
        giveOrDropItem(player, filled);
    }

    public static void saveIntoCarriedSchematic(
            Player player,
            ItemStack carriedStack,
            SlotAccess carriedAccess,
            CopiedStructure structure,
            Rotation rotation
    ) {
        if (carriedStack.getCount() == 1) {
            carriedAccess.set(createFilled(carriedStack, structure, rotation));
            return;
        }
        ItemStack filled = createFilled(carriedStack, structure, rotation);
        carriedStack.shrink(1);
        giveOrDropItem(player, filled);
    }

    public static void broadcastContainerChanges(Player player) {
        AbstractContainerMenu containerMenu = player.containerMenu;
        if (containerMenu != null) {
            containerMenu.slotsChanged(player.getInventory());
        }
    }

    private static void giveOrDropItem(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack) && !player.level().isClientSide()) {
            player.drop(stack, false);
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable(
                hasStructure(stack) ? "item.netpaste.schematic.filled" : "item.netpaste.schematic.empty"
        );
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        Level level = context.getLevel();
        InteractionHand otherHand = context.getHand() == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND;
        ItemStack otherStack = player.getItemInHand(otherHand);

        if (NetPasteToolItem.isTool(otherStack)) {
            if (player.isShiftKeyDown()) {
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                if (!NetPasteToolItem.isCreativeTool(otherStack)
                        && NetPasteToolItem.tryLinkNetwork(
                                level, player, otherStack, context.getClickedPos(), context.getClickedFace())) {
                    return InteractionResult.SUCCESS_SERVER;
                }
                if (hasStructure(stack)) {
                    NetPasteToolItem.handleOffhandSchematicShiftClear(player, otherStack);
                } else {
                    NetPasteToolItem.clearTool(otherStack, player);
                }
                return InteractionResult.SUCCESS_SERVER;
            }

            CopiedStructure structure = stack.get(ModDataComponents.COPIED_STRUCTURE);
            if (structure != null) {
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                    StructurePaster.paste(
                            serverLevel,
                            serverPlayer,
                            otherStack,
                            structure,
                            NetPasteToolItem.getRotation(stack),
                            context.getClickedPos(),
                            context.getClickedFace()
                    );
                }
                return InteractionResult.SUCCESS_SERVER;
            }

            if (otherStack.get(ModDataComponents.COPIED_STRUCTURE) != null) {
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                NetPasteToolItem.saveToolToSchematicInWorld(level, player, otherStack, stack);
                return InteractionResult.SUCCESS_SERVER;
            }

            return InteractionResult.PASS;
        }

        if (player.isShiftKeyDown() && hasStructure(stack)) {
            if (level.isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            clearFilledSchematicInWorld(level, player, stack);
            return InteractionResult.SUCCESS_SERVER;
        }

        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        InteractionHand otherHand = hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND;
        ItemStack otherStack = player.getItemInHand(otherHand);

        if (NetPasteToolItem.isTool(otherStack)) {
            if (player.isShiftKeyDown()) {
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                if (hasStructure(stack)) {
                    NetPasteToolItem.handleOffhandSchematicShiftClear(player, otherStack);
                } else {
                    NetPasteToolItem.clearTool(otherStack, player);
                }
                return InteractionResult.SUCCESS_SERVER;
            }

            CopiedStructure structure = stack.get(ModDataComponents.COPIED_STRUCTURE);
            if (structure != null) {
                BlockHitResult hit = NetPasteToolItem.raycastBlock(level, player, 1.0F);
                if (hit.getType() != HitResult.Type.BLOCK) {
                    return InteractionResult.PASS;
                }
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                    StructurePaster.paste(
                            serverLevel,
                            serverPlayer,
                            otherStack,
                            structure,
                            NetPasteToolItem.getRotation(stack),
                            hit.getBlockPos(),
                            hit.getDirection()
                    );
                }
                return InteractionResult.SUCCESS_SERVER;
            }

            if (otherStack.get(ModDataComponents.COPIED_STRUCTURE) != null) {
                if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                }
                NetPasteToolItem.saveToolToSchematicInWorld(level, player, otherStack, stack);
                return InteractionResult.SUCCESS_SERVER;
            }

            return InteractionResult.PASS;
        }

        if (player.isShiftKeyDown() && hasStructure(stack)) {
            if (level.isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            clearFilledSchematicInWorld(level, player, stack);
            return InteractionResult.SUCCESS_SERVER;
        }

        return InteractionResult.PASS;
    }

    @Override
    public boolean overrideStackedOnOther(
            ItemStack self,
            Slot slot,
            ClickAction clickAction,
            Player player
    ) {
        if (clickAction != ClickAction.SECONDARY || self.getCount() != 1) {
            return false;
        }
        CopiedStructure structure = self.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure == null) {
            return false;
        }
        ItemStack slotStack = slot.getItem();
        if (!isEmptySchematic(slotStack) || !slot.allowModification(player)) {
            return false;
        }

        saveIntoSchematic(player, slotStack, structure, NetPasteToolItem.getRotation(self));
        slot.setChanged();
        broadcastContainerChanges(player);
        player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.05F);
        return true;
    }

    @Override
    public boolean overrideOtherStackedOnMe(
            ItemStack self,
            ItemStack other,
            Slot slot,
            ClickAction clickAction,
            Player player,
            SlotAccess carriedItem
    ) {
        if (clickAction != ClickAction.SECONDARY || self.getCount() != 1) {
            return false;
        }
        CopiedStructure structure = self.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure == null || !isEmptySchematic(other)) {
            return false;
        }

        saveIntoCarriedSchematic(player, other, carriedItem, structure, NetPasteToolItem.getRotation(self));
        broadcastContainerChanges(player);
        player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.05F);
        return true;
    }

    @SuppressWarnings("deprecation")
    @Override
    public void appendHoverText(
            ItemStack stack,
            Item.TooltipContext context,
            TooltipDisplay display,
            Consumer<Component> builder,
            TooltipFlag tooltipFlag
    ) {
        CopiedStructure structure = stack.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure != null) {
            Vec3i size = structure.size();
            builder.accept(Component.translatable(
                    "tooltip.netpaste.schematic.contents",
                    size.getX(), size.getY(), size.getZ(), structure.blockCount()
            ).withStyle(ChatFormatting.GREEN));
            builder.accept(Component.translatable(
                    "tooltip.netpaste.rotation",
                    NetPasteToolItem.rotationDegrees(NetPasteToolItem.getRotation(stack))
            ).withStyle(ChatFormatting.AQUA));
            builder.accept(Component.translatable("tooltip.netpaste.schematic.paste_hint").withStyle(ChatFormatting.GRAY));
            builder.accept(Component.translatable("tooltip.netpaste.schematic.inventory_hint").withStyle(ChatFormatting.GRAY));
            builder.accept(Component.translatable("tooltip.netpaste.schematic.clear_hint").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        builder.accept(Component.translatable("tooltip.netpaste.schematic.empty_offhand_hint").withStyle(ChatFormatting.GRAY));
        builder.accept(Component.translatable("tooltip.netpaste.schematic.empty_inventory_hint").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static void clearFilledSchematicInWorld(Level level, Player player, ItemStack stack) {
        clearStructure(stack);
        MaterialPreviewService.clearPlayerCooldown(player.getUUID());
        level.playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT,
                SoundSource.PLAYERS,
                0.7F,
                0.8F
        );
        player.sendOverlayMessage(Component.translatable("message.netpaste.schematic.cleared").withStyle(ChatFormatting.YELLOW));
    }
}
