package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.NetPaste;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload.MaterialEntry;
import com.victorbrndls.netpaste.network.MaterialPreviewResponsePayload.Summary;
import com.victorbrndls.netpaste.storage.NetworkAccessResult.FailureReason;
import com.victorbrndls.netpaste.storage.NetworkProviderType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Renders the pre-paste materials breakdown panel on the middle-right edge of the screen.
 */
public final class MaterialPreviewHud {
    private static final int PADDING = 6;
    private static final int ROW_HEIGHT = 18;
    private static final int MAX_VISIBLE_ROWS = 10;
    private static final int MIN_VISIBLE_ROWS = 3;
    private static final int MIN_PANEL_WIDTH = 160;
    private static final int MAX_PANEL_WIDTH = 270;
    private static final int MAX_NAME_WIDTH = 110;
    private static final int SCREEN_MARGIN = 8;

    private static final int BG_COLOR = 0xCC12141A;
    private static final int DIVIDER_COLOR = 0x44FFFFFF;
    private static final int TEXT_PRIMARY = 0xFFEAEAEA;
    private static final int TEXT_MUTED = 0xFFAAAAAA;

    private static final int COLOR_GREEN = 0xFF55FF55;
    private static final int COLOR_AQUA = 0xFF55FFFF;
    private static final int COLOR_GOLD = 0xFFFFAA00;
    private static final int COLOR_RED = 0xFFFF5555;

    private static final int BORDER_GREEN = 0xAA55FF55;
    private static final int BORDER_AQUA = 0xAA55FFFF;
    private static final int BORDER_GOLD = 0xAAFFAA00;
    private static final int BORDER_RED = 0xAAFF5555;

    private MaterialPreviewHud() {}

    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerBelow(
                VanillaGuiLayers.CHAT,
                NetPaste.id("material_preview_hud"),
                MaterialPreviewHud::render
        );
    }

    private static void render(GuiGraphicsExtractor guiGraphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null
                || mc.options.hideGui
                || mc.screen != null
                || mc.gui.getDebugOverlay().showDebugScreen()
                || !MaterialPreviewClient.shouldRender()) {
            return;
        }

        MaterialPreviewResponsePayload data = MaterialPreviewClient.getLatestResponse();
        if (data == null) {
            return;
        }

        Font font = mc.font;
        int guiWidth = guiGraphics.guiWidth();
        int guiHeight = guiGraphics.guiHeight();
        Summary summary = data.summary();

        StatusStyle status = resolveStatusStyle(data);
        Component titleLeft = buildTitleComponent(data);
        Component subtitle = buildSubtitleComponent(data);

        int maxRows = Math.clamp((guiHeight - 90) / ROW_HEIGHT, MIN_VISIBLE_ROWS, MAX_VISIBLE_ROWS);
        int visibleRows = Math.min(data.entries().size(), maxRows);
        int hiddenCount = Math.max(0, summary.totalItemTypes() - visibleRows);

        List<RowView> rows = new ArrayList<>(visibleRows);
        int maxRowWidth = 0;
        for (int i = 0; i < visibleRows; i++) {
            RowView row = buildRowView(font, data.entries().get(i));
            rows.add(row);
            int rowWidth = 20 + Math.min(MAX_NAME_WIDTH, font.width(row.fullName())) + 10 + row.countWidth();
            if (rowWidth > maxRowWidth) {
                maxRowWidth = rowWidth;
            }
        }

        Component emptyLabel = visibleRows == 0
                ? Component.translatable("hud.netpaste.nothing_to_place").withStyle(ChatFormatting.YELLOW)
                : Component.empty();
        Component footerLabel = hiddenCount > 0
                ? Component.translatable("hud.netpaste.more_items", hiddenCount).withStyle(ChatFormatting.GRAY)
                : Component.empty();

        int titleWidth = font.width(titleLeft) + 12 + font.width(status.label());
        int subtitleWidth = font.width(subtitle);
        int contentWidth = Math.max(
                Math.max(titleWidth, subtitleWidth),
                Math.max(maxRowWidth, Math.max(font.width(emptyLabel), font.width(footerLabel)))
        );

        int maxAllowedWidth = Math.max(120, Math.min(MAX_PANEL_WIDTH, guiWidth - SCREEN_MARGIN * 2));
        int minAllowedWidth = Math.min(MIN_PANEL_WIDTH, maxAllowedWidth);
        int panelWidth = Math.clamp(contentWidth + PADDING * 2, minAllowedWidth, maxAllowedWidth);
        int innerWidth = panelWidth - PADDING * 2;

        int rowsHeight = visibleRows > 0 ? visibleRows * ROW_HEIGHT : 14;
        int footerHeight = hiddenCount > 0 ? 12 : 0;
        int panelHeight = PADDING + 27 + rowsHeight + footerHeight + PADDING - 2;

        int x = Math.max(SCREEN_MARGIN, guiWidth - panelWidth - SCREEN_MARGIN);
        int maxY = Math.max(SCREEN_MARGIN, guiHeight - panelHeight - SCREEN_MARGIN);
        int y = Math.clamp((guiHeight - panelHeight) / 2, SCREEN_MARGIN, maxY);

        guiGraphics.fill(x, y, x + panelWidth, y + panelHeight, BG_COLOR);
        guiGraphics.outline(x, y, panelWidth, panelHeight, status.borderColor());

        int leftX = x + PADDING;
        int rightX = x + panelWidth - PADDING;

        int statusWidth = font.width(status.label());
        guiGraphics.text(font, status.label(), rightX - statusWidth, y + PADDING, status.textColor());
        int maxTitleWidth = Math.max(20, innerWidth - statusWidth - 8);
        if (font.width(titleLeft) <= maxTitleWidth) {
            guiGraphics.text(font, titleLeft, leftX, y + PADDING, TEXT_PRIMARY);
        } else {
            guiGraphics.text(font, truncateText(font, titleLeft.getString(), maxTitleWidth), leftX, y + PADDING, TEXT_PRIMARY);
        }

        int subtitleY = y + PADDING + 11;
        if (font.width(subtitle) <= innerWidth) {
            guiGraphics.text(font, subtitle, leftX, subtitleY, TEXT_MUTED);
        } else {
            guiGraphics.text(font, truncateText(font, subtitle.getString(), innerWidth), leftX, subtitleY, TEXT_MUTED);
        }

        int dividerY = y + PADDING + 23;
        guiGraphics.fill(leftX, dividerY, rightX, dividerY + 1, DIVIDER_COLOR);

        int rowsStartY = y + PADDING + 27;
        if (visibleRows == 0) {
            guiGraphics.text(font, emptyLabel, leftX, rowsStartY + 2, COLOR_GOLD);
        } else {
            for (int i = 0; i < rows.size(); i++) {
                RowView row = rows.get(i);
                int rowY = rowsStartY + i * ROW_HEIGHT;
                guiGraphics.fakeItem(row.stack(), leftX, rowY + 1);

                int countX = rightX - row.countWidth();
                int nameX = leftX + 20;
                int availableNameWidth = Math.max(24, countX - nameX - 6);
                String name = truncateText(font, row.fullName(), Math.min(MAX_NAME_WIDTH, availableNameWidth));
                guiGraphics.text(font, name, nameX, rowY + 5, TEXT_PRIMARY);
                guiGraphics.text(font, row.countText(), countX, rowY + 5, row.countColor());
            }
        }

        if (hiddenCount > 0) {
            int footerY = rowsStartY + rowsHeight + 2;
            guiGraphics.text(font, footerLabel, leftX, footerY, TEXT_MUTED);
        }
    }

    private static StatusStyle resolveStatusStyle(MaterialPreviewResponsePayload data) {
        Summary summary = data.summary();
        if (data.placeableBlocks() == 0) {
            return new StatusStyle(
                    Component.translatable("hud.netpaste.status.blocked"),
                    COLOR_RED,
                    BORDER_RED
            );
        }
        if (summary.missingItemTypes() > 0) {
            return new StatusStyle(
                    Component.translatable("hud.netpaste.status.missing"),
                    COLOR_RED,
                    BORDER_RED
            );
        }
        if (summary.autocraftableItemTypes() > 0) {
            return new StatusStyle(
                    Component.translatable("hud.netpaste.status.autocraft"),
                    COLOR_GOLD,
                    BORDER_GOLD
            );
        }
        if (summary.craftingItemTypes() > 0) {
            return new StatusStyle(
                    Component.translatable("hud.netpaste.status.crafting"),
                    COLOR_AQUA,
                    BORDER_AQUA
            );
        }
        return new StatusStyle(
                Component.translatable("hud.netpaste.status.ready"),
                COLOR_GREEN,
                BORDER_GREEN
        );
    }

    private static Component buildTitleComponent(MaterialPreviewResponsePayload data) {
        MutableComponent title = Component.translatable("hud.netpaste.title").withStyle(ChatFormatting.WHITE);
        title.append(Component.literal(" \u00B7 ").withStyle(ChatFormatting.DARK_GRAY));
        if (data.skippedBlocks() > 0) {
            title.append(Component.translatable(
                    "hud.netpaste.blocks_skipped",
                    formatCount(data.placeableBlocks()),
                    formatCount(data.skippedBlocks())
            ).withStyle(ChatFormatting.YELLOW));
        } else {
            title.append(Component.translatable(
                    "hud.netpaste.blocks",
                    formatCount(data.placeableBlocks())
            ).withStyle(ChatFormatting.GRAY));
        }
        return title;
    }

    private static Component buildSubtitleComponent(MaterialPreviewResponsePayload data) {
        MutableComponent subtitle = Component.empty();
        if (data.providerType().isPresent()) {
            NetworkProviderType provider = data.providerType().get();
            if (data.networkFailure().isPresent()) {
                FailureReason reason = data.networkFailure().get();
                ChatFormatting color = reason == FailureReason.OUT_OF_RANGE || reason == FailureReason.NETWORK_OFFLINE
                        ? ChatFormatting.RED
                        : ChatFormatting.YELLOW;
                subtitle.append(Component.translatable(
                        "hud.netpaste.network.error",
                        provider.displayName(),
                        reason.message()
                ).withStyle(color));
            } else if (!data.hasAutocraftPermission()) {
                subtitle.append(Component.translatable(
                        "hud.netpaste.network.no_craft_perm",
                        provider.displayName()
                ).withStyle(ChatFormatting.YELLOW));
            } else {
                subtitle.append(provider.displayName().copy().withStyle(ChatFormatting.AQUA));
            }
        } else {
            subtitle.append(Component.translatable("hud.netpaste.network.inventory_only").withStyle(ChatFormatting.GRAY));
        }

        Summary summary = data.summary();
        List<Component> summaryParts = new ArrayList<>(3);
        if (summary.missingItemTypes() > 0) {
            summaryParts.add(Component.translatable("hud.netpaste.summary.missing", summary.missingItemTypes())
                    .withStyle(ChatFormatting.RED));
        }
        if (summary.autocraftableItemTypes() > 0) {
            summaryParts.add(Component.translatable("hud.netpaste.summary.craft", summary.autocraftableItemTypes())
                    .withStyle(ChatFormatting.GOLD));
        }
        if (summary.craftingItemTypes() > 0) {
            summaryParts.add(Component.translatable("hud.netpaste.summary.crafting", summary.craftingItemTypes())
                    .withStyle(ChatFormatting.AQUA));
        }

        if (!summaryParts.isEmpty()) {
            subtitle.append(Component.literal(" \u00B7 ").withStyle(ChatFormatting.DARK_GRAY));
            for (int i = 0; i < summaryParts.size(); i++) {
                if (i > 0) {
                    subtitle.append(Component.literal(", ").withStyle(ChatFormatting.DARK_GRAY));
                }
                subtitle.append(summaryParts.get(i));
            }
        }
        return subtitle;
    }

    private static RowView buildRowView(Font font, MaterialEntry entry) {
        ItemStack stack = new ItemStack(entry.item());
        String fullName = stack.getHoverName().getString();

        String availStr = formatCount(entry.available());
        String reqStr = formatCount(entry.required());
        int unavailable = entry.unavailable();

        Component countText;
        int countColor;
        if (unavailable > 0) {
            countColor = COLOR_RED;
            if (entry.crafting() > 0) {
                countText = Component.translatable(
                        "hud.netpaste.row.missing_and_crafting",
                        availStr,
                        reqStr,
                        formatCount(entry.crafting()),
                        formatCount(unavailable)
                );
            } else {
                countText = Component.translatable(
                        "hud.netpaste.row.missing",
                        availStr,
                        reqStr,
                        formatCount(unavailable)
                );
            }
        } else if (entry.autocraftable() > 0) {
            countColor = COLOR_GOLD;
            if (entry.crafting() > 0) {
                countText = Component.translatable(
                        "hud.netpaste.row.autocraft_and_crafting",
                        availStr,
                        reqStr,
                        formatCount(entry.crafting()),
                        formatCount(entry.autocraftable())
                );
            } else {
                countText = Component.translatable(
                        "hud.netpaste.row.autocraft",
                        availStr,
                        reqStr,
                        formatCount(entry.autocraftable())
                );
            }
        } else if (entry.crafting() > 0) {
            countColor = COLOR_AQUA;
            countText = Component.translatable(
                    "hud.netpaste.row.crafting",
                    availStr,
                    reqStr,
                    formatCount(entry.crafting())
            );
        } else {
            countColor = COLOR_GREEN;
            countText = Component.translatable("hud.netpaste.row.ready", availStr, reqStr);
        }

        return new RowView(stack, fullName, countText, font.width(countText), countColor);
    }

    private static String formatCount(int count) {
        if (count >= 10_000) {
            return String.format(Locale.ROOT, "%.1fk", count / 1000.0);
        }
        return Integer.toString(count);
    }

    private static String truncateText(Font font, String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "...";
        int ellipsisWidth = font.width(ellipsis);
        if (maxWidth <= ellipsisWidth) {
            return "";
        }
        return font.plainSubstrByWidth(text, maxWidth - ellipsisWidth) + ellipsis;
    }

    private record StatusStyle(Component label, int textColor, int borderColor) {}

    private record RowView(ItemStack stack, String fullName, Component countText, int countWidth, int countColor) {}
}
