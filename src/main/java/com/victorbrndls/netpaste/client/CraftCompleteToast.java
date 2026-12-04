package com.victorbrndls.netpaste.client;

import com.victorbrndls.netpaste.network.CraftCompleteNotificationPayload;
import com.victorbrndls.netpaste.registry.ModItems;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client toast notification displayed when tracked NetPaste autocrafting jobs finish.
 */
public final class CraftCompleteToast implements Toast {
    private static final Identifier BACKGROUND_SPRITE = Identifier.withDefaultNamespace("toast/advancement");
    private static final long TIME_VISIBLE_MS = 5000L;
    private static final int READY_TITLE_COLOR = 0xFF55FF55;
    private static final int PARTIAL_TITLE_COLOR = 0xFFFFAA00;
    private static final int BODY_TEXT_COLOR = 0xFFFFFFFF;

    private final ItemStack icon;
    private final Component title;
    private final int titleColor;
    private final List<FormattedCharSequence> lines;
    private final int height;
    private Toast.Visibility wantedVisibility = Toast.Visibility.HIDE;

    public CraftCompleteToast(CraftCompleteNotificationPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;

        this.icon = ModItems.NETPASTE_TOOL.toStack();
        this.title = Component.translatable(
                payload.readyToPaste()
                        ? "toast.netpaste.craft_complete.ready_title"
                        : "toast.netpaste.craft_complete.partial_title"
        );
        this.titleColor = payload.readyToPaste() ? READY_TITLE_COLOR : PARTIAL_TITLE_COLOR;

        Component body = payload.readyToPaste()
                ? Component.translatable("toast.netpaste.craft_complete.ready_body", payload.providerType().displayName())
                : Component.translatable("toast.netpaste.craft_complete.partial_body", payload.missingTypes());
        this.lines = font.split(body, width() - 30 - 5);
        this.height = Toast.super.height() + Math.max(0, lines.size() - 1) * font.lineHeight;
    }

    public static void registerClientPayloadHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(CraftCompleteNotificationPayload.TYPE, CraftCompleteToast::handlePayload);
    }

    private static void handlePayload(CraftCompleteNotificationPayload payload, IPayloadContext context) {
        Minecraft mc = Minecraft.getInstance();
        mc.getToastManager().addToast(new CraftCompleteToast(payload));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(
                SoundEvents.EXPERIENCE_ORB_PICKUP,
                payload.readyToPaste() ? 1.2F : 0.85F,
                0.5F
        ));
    }

    @Override
    public Toast.Visibility getWantedVisibility() {
        return wantedVisibility;
    }

    @Override
    public void update(ToastManager toastManager, long visibilityTime) {
        this.wantedVisibility = (double) visibilityTime >= TIME_VISIBLE_MS
                * toastManager.getNotificationDisplayTimeMultiplier()
                ? Toast.Visibility.HIDE
                : Toast.Visibility.SHOW;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor guiGraphics, Font font, long visibilityTime) {
        guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND_SPRITE, 160, 32, 0, 0, 0, 0, this.width(), 8);
        int middleHeight = height - 16;
        for (int middleY = 0; middleY < middleHeight; middleY += 16) {
            int tileHeight = Math.min(middleHeight - middleY, 16);
            guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND_SPRITE, 160, 32, 0, 8, 0, 8 + middleY,
                    this.width(), tileHeight);
        }
        guiGraphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND_SPRITE, 160, 32, 0, 32 - 8, 0, height - 8,
                this.width(), 8);

        guiGraphics.item(icon, 8, 8);
        guiGraphics.text(font, title, 30, 7, titleColor, false);

        int lineY = 18;
        for (FormattedCharSequence line : lines) {
            guiGraphics.text(font, line, 30, lineY, BODY_TEXT_COLOR, false);
            lineY += font.lineHeight;
        }
    }

    @Override
    public int height() {
        return height;
    }
}
