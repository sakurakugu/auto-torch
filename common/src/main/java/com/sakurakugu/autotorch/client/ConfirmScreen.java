package com.sakurakugu.autotorch.client;

import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;

/** 旧版没有通用 ConfirmScreen，用现有 Screen 与 Button 提供同样的确认框。 */
final class ConfirmScreen extends Screen {
    private final Screen previous;
    private final ITextComponent message;
    private final Runnable onConfirm;

    ConfirmScreen(Screen previous, ITextComponent title, ITextComponent message, Runnable onConfirm) {
        super(title);
        this.previous = previous;
        this.message = message;
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        int buttonWidth = 150;
        int gap = 8;
        int left = (width - buttonWidth * 2 - gap) / 2;
        int y = height / 2 + 30;
        addButton(ButtonBuilder.builder(new TextComponentTranslation("gui.yes"), button -> onConfirm.run())
                .bounds(left, y, buttonWidth, 20).build());
        addButton(ButtonBuilder.builder(new TextComponentTranslation("gui.no"), button -> onClose())
                .bounds(left + buttonWidth + gap, y, buttonWidth, 20).build());
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTicks) {
        renderBackground();
        drawCenteredString(font, LegacyText.string(title), width / 2, height / 2 - 50, 0xFFFFFF);
        java.util.List<String> lines = font.listFormattedStringToWidth(
                LegacyText.string(message), Math.min(300, width - 40));
        int y = height / 2 - 28;
        for (String line : lines) {
            drawCenteredString(font, line, width / 2, y, 0xFFFFFF);
            y += font.FONT_HEIGHT + 2;
        }
        super.render(mouseX, mouseY, partialTicks);
    }

    @Override
    public void onClose() {
        minecraft.displayGuiScreen(previous);
    }
}
