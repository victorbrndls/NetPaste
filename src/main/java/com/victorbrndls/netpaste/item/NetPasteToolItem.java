package com.victorbrndls.netpaste.item;

import com.victorbrndls.netpaste.data.CopiedStructure;
import com.victorbrndls.netpaste.paste.AutocraftQueueManager;
import com.victorbrndls.netpaste.paste.MaterialPreviewService;
import com.victorbrndls.netpaste.paste.StructurePaster;
import com.victorbrndls.netpaste.registry.ModDataComponents;
import com.victorbrndls.netpaste.storage.LinkedNetwork;
import com.victorbrndls.netpaste.storage.NetworkAccessResult;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import com.victorbrndls.netpaste.storage.StorageNetworkManager;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public class NetPasteToolItem extends Item {
    public static final int MAX_AXIS_SIZE = 64;
    public static final int MAX_VOLUME = 32_768;
    public static final double MAX_REACH = 20.0;

    private final boolean creative;

    public NetPasteToolItem(Properties properties) {
        this(properties, false);
    }

    public NetPasteToolItem(Properties properties, boolean creative) {
        super(properties);
        this.creative = creative;
    }

    public boolean isCreative() {
        return creative;
    }

    public static boolean isTool(ItemStack stack) {
        return stack.getItem() instanceof NetPasteToolItem;
    }

    public static boolean isCreativeTool(ItemStack stack) {
        return stack.getItem() instanceof NetPasteToolItem tool && tool.isCreative();
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        Level level = context.getLevel();
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        InteractionHand otherHand = context.getHand() == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND;
        ItemStack otherStack = player.getItemInHand(otherHand);

        if (player.isShiftKeyDown()) {
            if (!isCreativeTool(stack)
                    && tryLinkNetwork(level, player, stack, context.getClickedPos(), context.getClickedFace())) {
                return InteractionResult.SUCCESS_SERVER;
            }
            if (SchematicItem.isFilledSchematic(otherStack)) {
                handleOffhandSchematicShiftClear(player, stack);
                return InteractionResult.SUCCESS_SERVER;
            }
            clearTool(stack, player);
            return InteractionResult.SUCCESS_SERVER;
        }

        if (SchematicItem.isEmptySchematic(otherStack) && stack.get(ModDataComponents.COPIED_STRUCTURE) != null) {
            saveToolToSchematicInWorld(level, player, stack, otherStack);
            return InteractionResult.SUCCESS_SERVER;
        }

        interactWithBlock(level, player, stack, otherStack, context.getClickedPos(), context.getClickedFace());
        return InteractionResult.SUCCESS_SERVER;
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        InteractionHand otherHand = hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND
                : InteractionHand.MAIN_HAND;
        ItemStack otherStack = player.getItemInHand(otherHand);

        if (player.isShiftKeyDown()) {
            if (level.isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            if (SchematicItem.isFilledSchematic(otherStack)) {
                handleOffhandSchematicShiftClear(player, stack);
            } else {
                clearTool(stack, player);
            }
            return InteractionResult.SUCCESS_SERVER;
        }

        if (SchematicItem.isEmptySchematic(otherStack) && stack.get(ModDataComponents.COPIED_STRUCTURE) != null) {
            if (level.isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            saveToolToSchematicInWorld(level, player, stack, otherStack);
            return InteractionResult.SUCCESS_SERVER;
        }

        BlockHitResult hit = raycastBlock(level, player, 1.0F);
        if (hit.getType() != HitResult.Type.BLOCK) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }

        interactWithBlock(level, player, stack, otherStack, hit.getBlockPos(), hit.getDirection());
        return InteractionResult.SUCCESS_SERVER;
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
        ItemStack slotStack = slot.getItem();

        CopiedStructure toolStructure = self.get(ModDataComponents.COPIED_STRUCTURE);
        if (toolStructure != null && SchematicItem.isEmptySchematic(slotStack)) {
            if (!slot.allowModification(player)) {
                return false;
            }
            SchematicItem.saveIntoSchematic(player, slotStack, toolStructure, getRotation(self));
            slot.setChanged();
            SchematicItem.broadcastContainerChanges(player);
            player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.0F);
            return true;
        }

        if (SchematicItem.isFilledSchematic(slotStack)) {
            loadSchematicIntoTool(player, self, slotStack);
            SchematicItem.broadcastContainerChanges(player);
            player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.15F);
            return true;
        }

        return false;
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

        CopiedStructure toolStructure = self.get(ModDataComponents.COPIED_STRUCTURE);
        if (toolStructure != null && SchematicItem.isEmptySchematic(other)) {
            SchematicItem.saveIntoCarriedSchematic(player, other, carriedItem, toolStructure, getRotation(self));
            SchematicItem.broadcastContainerChanges(player);
            player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.0F);
            return true;
        }

        if (SchematicItem.isFilledSchematic(other) && slot.allowModification(player)) {
            loadSchematicIntoTool(player, self, other);
            slot.setChanged();
            SchematicItem.broadcastContainerChanges(player);
            player.playSound(SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.7F, 1.15F);
            return true;
        }

        return false;
    }

    public static BlockHitResult raycastBlock(Level level, Player player, float partialTick) {
        double range = Math.max(MAX_REACH, player.blockInteractionRange());
        Vec3 from = player.getEyePosition(partialTick);
        Vec3 viewVector = player.getViewVector(partialTick);
        Vec3 to = from.add(viewVector.scale(range));
        return level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    private static void interactWithBlock(
            Level level,
            Player player,
            ItemStack stack,
            ItemStack otherStack,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        if (SchematicItem.isFilledSchematic(otherStack)) {
            CopiedStructure schematicStructure = otherStack.get(ModDataComponents.COPIED_STRUCTURE);
            if (schematicStructure != null
                    && level instanceof ServerLevel serverLevel
                    && player instanceof ServerPlayer serverPlayer) {
                StructurePaster.paste(
                        serverLevel,
                        serverPlayer,
                        stack,
                        schematicStructure,
                        getRotation(otherStack),
                        clickedPos,
                        clickedFace
                );
            }
            return;
        }

        CopiedStructure structure = stack.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure != null) {
            if (level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer) {
                StructurePaster.paste(serverLevel, serverPlayer, stack, structure, getRotation(stack), clickedPos, clickedFace);
            }
            return;
        }

        GlobalPos start = stack.get(ModDataComponents.SELECTION_START);
        if (start != null) {
            handleSecondCorner(level, player, stack, start, clickedPos);
            return;
        }

        setFirstCorner(level, player, stack, clickedPos, "message.netpaste.corner1_set", ChatFormatting.AQUA);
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
        if (isCreativeTool(stack)) {
            builder.accept(Component.translatable("tooltip.netpaste.creative_mode").withStyle(ChatFormatting.LIGHT_PURPLE));
        } else {
            appendNetworkTooltip(stack, builder);
        }

        CopiedStructure structure = stack.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure != null) {
            Vec3i size = structure.size();
            builder.accept(Component.translatable(
                    "tooltip.netpaste.copied",
                    size.getX(), size.getY(), size.getZ(), structure.blockCount()
            ).withStyle(ChatFormatting.GREEN));
            builder.accept(Component.translatable(
                    "tooltip.netpaste.rotation",
                    rotationDegrees(getRotation(stack))
            ).withStyle(ChatFormatting.AQUA));
            builder.accept(Component.translatable("tooltip.netpaste.copied_hint").withStyle(ChatFormatting.GRAY));
            builder.accept(Component.translatable("tooltip.netpaste.rotate_hint").withStyle(ChatFormatting.GRAY));
            builder.accept(Component.translatable("tooltip.netpaste.clear_hint").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        GlobalPos start = stack.get(ModDataComponents.SELECTION_START);
        if (start != null) {
            BlockPos pos = start.pos();
            builder.accept(Component.translatable(
                    "tooltip.netpaste.corner1",
                    pos.getX(), pos.getY(), pos.getZ()
            ).withStyle(ChatFormatting.AQUA));
            builder.accept(Component.translatable("tooltip.netpaste.corner1_hint").withStyle(ChatFormatting.GRAY));
            builder.accept(Component.translatable("tooltip.netpaste.clear_hint").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        builder.accept(Component.translatable("tooltip.netpaste.idle").withStyle(ChatFormatting.GRAY));
    }

    private static void appendNetworkTooltip(ItemStack stack, Consumer<Component> builder) {
        LinkedNetwork linked = stack.get(ModDataComponents.LINKED_NETWORK);
        if (linked != null) {
            BlockPos pos = linked.pos().pos();
            if (linked.pos().dimension().equals(Level.OVERWORLD)) {
                builder.accept(Component.translatable(
                        "tooltip.netpaste.linked",
                        linked.type().displayName(),
                        pos.getX(), pos.getY(), pos.getZ()
                ).withStyle(ChatFormatting.GREEN));
            } else {
                builder.accept(Component.translatable(
                        "tooltip.netpaste.linked_dim",
                        linked.type().displayName(),
                        pos.getX(), pos.getY(), pos.getZ(),
                        linked.pos().dimension().identifier().toString()
                ).withStyle(ChatFormatting.GREEN));
            }
        } else {
            builder.accept(Component.translatable("tooltip.netpaste.unlinked").withStyle(ChatFormatting.RED));
            if (StorageNetworkManager.hasAnyProvider()) {
                builder.accept(Component.translatable("tooltip.netpaste.link_hint").withStyle(ChatFormatting.DARK_GRAY));
            }
        }
    }

    static boolean tryLinkNetwork(
            Level level,
            Player player,
            ItemStack stack,
            BlockPos clickedPos,
            Direction clickedFace
    ) {
        Optional<NetworkProviderType> providerOpt =
                StorageNetworkManager.findLinkableProvider(level, clickedPos, clickedFace);
        if (providerOpt.isEmpty()) {
            return false;
        }

        NetworkProviderType provider = providerOpt.get();
        stack.set(
                ModDataComponents.LINKED_NETWORK.get(),
                new LinkedNetwork(provider, GlobalPos.of(level.dimension(), clickedPos))
        );
        level.playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.EXPERIENCE_ORB_PICKUP,
                SoundSource.PLAYERS,
                0.5F,
                1.1F
        );

        if (player instanceof ServerPlayer serverPlayer) {
            NetworkAccessResult status = StorageNetworkManager.resolve(stack, serverPlayer);
            if (status instanceof NetworkAccessResult.Connected) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.linked",
                        provider.displayName(),
                        clickedPos.getX(), clickedPos.getY(), clickedPos.getZ()
                ).withStyle(ChatFormatting.GREEN));
            } else if (status instanceof NetworkAccessResult.Failed failed) {
                player.sendOverlayMessage(Component.translatable(
                        "message.netpaste.linked_warning",
                        provider.displayName(),
                        clickedPos.getX(), clickedPos.getY(), clickedPos.getZ(),
                        failed.reason().message()
                ).withStyle(ChatFormatting.YELLOW));
            }
        }
        return true;
    }

    private static void setFirstCorner(
            Level level,
            Player player,
            ItemStack stack,
            BlockPos pos,
            String translationKey,
            ChatFormatting color
    ) {
        stack.set(ModDataComponents.SELECTION_START.get(), GlobalPos.of(level.dimension(), pos));
        player.sendOverlayMessage(Component.translatable(translationKey, pos.getX(), pos.getY(), pos.getZ()).withStyle(color));
    }

    private static void handleSecondCorner(
            Level level,
            Player player,
            ItemStack stack,
            GlobalPos start,
            BlockPos clickedPos
    ) {
        if (!start.dimension().equals(level.dimension())) {
            setFirstCorner(level, player, stack, clickedPos, "message.netpaste.corner1_reset_dimension", ChatFormatting.YELLOW);
            return;
        }

        int dx = Math.abs(clickedPos.getX() - start.pos().getX()) + 1;
        int dy = Math.abs(clickedPos.getY() - start.pos().getY()) + 1;
        int dz = Math.abs(clickedPos.getZ() - start.pos().getZ()) + 1;
        long volume = (long) dx * dy * dz;

        if (dx > MAX_AXIS_SIZE || dy > MAX_AXIS_SIZE || dz > MAX_AXIS_SIZE || volume > MAX_VOLUME) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.selection_too_large", MAX_AXIS_SIZE, MAX_VOLUME
            ).withStyle(ChatFormatting.RED));
            return;
        }

        CopiedStructure structure = CopiedStructure.capture(level, start.pos(), clickedPos);
        if (structure.isEmpty()) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.copy_empty").withStyle(ChatFormatting.YELLOW));
            return;
        }

        stack.remove(ModDataComponents.SELECTION_START.get());
        stack.remove(ModDataComponents.PASTE_ROTATION.get());
        stack.set(ModDataComponents.COPIED_STRUCTURE.get(), structure);
        if (!level.isClientSide() && !isCreativeTool(stack)) {
            AutocraftQueueManager.clearPassiveWatches(player.getUUID());
        }

        Vec3i size = structure.size();
        player.sendOverlayMessage(Component.translatable(
                "message.netpaste.copied",
                structure.blockCount(), size.getX(), size.getY(), size.getZ()
        ).withStyle(ChatFormatting.GREEN));
    }

    static void clearTool(ItemStack stack, Player player) {
        boolean removedStart = stack.remove(ModDataComponents.SELECTION_START.get()) != null;
        boolean removedStructure = stack.remove(ModDataComponents.COPIED_STRUCTURE.get()) != null;
        stack.remove(ModDataComponents.PASTE_ROTATION.get());
        AutocraftQueueManager.CancelResult cancelResult = !player.level().isClientSide() && !isCreativeTool(stack)
                ? AutocraftQueueManager.cancelPlayerQueues(player.getUUID())
                : new AutocraftQueueManager.CancelResult(0, 0);

        if ((removedStart || removedStructure) && cancelResult.cancelledPending() > 0) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.cleared_with_crafts",
                    cancelResult.cancelledPending()
            ).withStyle(ChatFormatting.YELLOW));
        } else if (removedStart || removedStructure) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.cleared").withStyle(ChatFormatting.YELLOW));
        } else if (cancelResult.cancelledPending() > 0) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.autocraft.cancelled",
                    cancelResult.cancelledPending()
            ).withStyle(ChatFormatting.YELLOW));
        } else if (cancelResult.stoppedWatching() > 0) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.autocraft.stopped_watching")
                    .withStyle(ChatFormatting.YELLOW));
        } else {
            player.sendOverlayMessage(Component.translatable("message.netpaste.nothing_to_clear").withStyle(ChatFormatting.GRAY));
        }
    }

    static void handleOffhandSchematicShiftClear(Player player, ItemStack toolStack) {
        if (isCreativeTool(toolStack)) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.schematic.offhand_clear_hint")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        AutocraftQueueManager.CancelResult cancelResult = !player.level().isClientSide()
                ? AutocraftQueueManager.cancelPlayerQueues(player.getUUID())
                : new AutocraftQueueManager.CancelResult(0, 0);

        if (cancelResult.cancelledPending() > 0) {
            player.sendOverlayMessage(Component.translatable(
                    "message.netpaste.autocraft.cancelled",
                    cancelResult.cancelledPending()
            ).withStyle(ChatFormatting.YELLOW));
        } else if (cancelResult.stoppedWatching() > 0) {
            player.sendOverlayMessage(Component.translatable("message.netpaste.autocraft.stopped_watching")
                    .withStyle(ChatFormatting.YELLOW));
        } else {
            player.sendOverlayMessage(Component.translatable("message.netpaste.schematic.offhand_clear_hint")
                    .withStyle(ChatFormatting.GRAY));
        }
    }

    static void saveToolToSchematicInWorld(
            Level level,
            Player player,
            ItemStack toolStack,
            ItemStack schematicStack
    ) {
        CopiedStructure structure = toolStack.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure == null) {
            return;
        }
        Rotation rotation = getRotation(toolStack);
        SchematicItem.saveIntoSchematic(player, schematicStack, structure, rotation);
        toolStack.remove(ModDataComponents.COPIED_STRUCTURE.get());
        toolStack.remove(ModDataComponents.PASTE_ROTATION.get());
        MaterialPreviewService.clearPlayerCooldown(player.getUUID());

        level.playSound(
                null,
                player.getX(),
                player.getY(),
                player.getZ(),
                SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT,
                SoundSource.PLAYERS,
                0.7F,
                1.0F
        );
        Vec3i size = structure.size();
        player.sendOverlayMessage(Component.translatable(
                "message.netpaste.schematic.saved",
                size.getX(), size.getY(), size.getZ(), structure.blockCount()
        ).withStyle(ChatFormatting.GREEN));
    }

    static void loadSchematicIntoTool(Player player, ItemStack toolStack, ItemStack schematicStack) {
        CopiedStructure structure = schematicStack.get(ModDataComponents.COPIED_STRUCTURE);
        if (structure == null) {
            return;
        }
        toolStack.remove(ModDataComponents.SELECTION_START.get());
        toolStack.set(ModDataComponents.COPIED_STRUCTURE.get(), structure);
        Rotation rotation = getRotation(schematicStack);
        if (rotation == Rotation.NONE) {
            toolStack.remove(ModDataComponents.PASTE_ROTATION.get());
        } else {
            toolStack.set(ModDataComponents.PASTE_ROTATION.get(), rotation);
        }
        if (!player.level().isClientSide()) {
            if (!isCreativeTool(toolStack)) {
                AutocraftQueueManager.clearPassiveWatches(player.getUUID());
            }
            MaterialPreviewService.clearPlayerCooldown(player.getUUID());
        }
    }

    public static Rotation getRotation(ItemStack stack) {
        return stack.getOrDefault(ModDataComponents.PASTE_ROTATION, Rotation.NONE);
    }

    public static int rotationDegrees(Rotation rotation) {
        return switch (rotation) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 270;
        };
    }

    /**
     * Returns the NetPaste Tool held in the player's main hand or offhand, or {@link ItemStack#EMPTY}.
     */
    public static ItemStack findHeldTool(Player player) {
        ItemStack mainHand = player.getMainHandItem();
        if (isTool(mainHand)) {
            return mainHand;
        }
        ItemStack offhand = player.getOffhandItem();
        if (isTool(offhand)) {
            return offhand;
        }
        return ItemStack.EMPTY;
    }

    /**
     * Resolves the currently active structure for previewing, rotating, and pasting.
     * Prioritizes a filled Schematic held in the opposite hand over the tool's own clipboard.
     */
    public static @Nullable ActiveStructure resolveActiveStructure(Player player) {
        ItemStack mainHand = player.getMainHandItem();
        ItemStack offhand = player.getOffhandItem();

        ItemStack tool;
        ItemStack other;
        if (isTool(mainHand)) {
            tool = mainHand;
            other = offhand;
        } else if (isTool(offhand)) {
            tool = offhand;
            other = mainHand;
        } else {
            return null;
        }

        if (SchematicItem.isFilledSchematic(other)) {
            CopiedStructure schematicStructure = other.get(ModDataComponents.COPIED_STRUCTURE);
            if (schematicStructure != null) {
                return new ActiveStructure(tool, other, schematicStructure, true);
            }
        }

        CopiedStructure toolStructure = tool.get(ModDataComponents.COPIED_STRUCTURE);
        if (toolStructure != null) {
            return new ActiveStructure(tool, tool, toolStructure, false);
        }

        return null;
    }

    public record ActiveStructure(
            ItemStack toolStack,
            ItemStack sourceStack,
            CopiedStructure structure,
            boolean fromSchematic
    ) {}
}
