package com.sakurakugu.autotorch.client;

import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.TaskHistoryPayload;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;

import java.util.List;

/** 旧版没有原版 ConfirmScreen，这里提供同样语义的撤回确认界面。 */
final class UndoConfirmScreen extends Screen {
    private final Screen parent;
    private final ITextComponent message;

    UndoConfirmScreen(Screen parent, ITextComponent title, ITextComponent message) {
        super(title);
        this.parent = parent;
        this.message = message;
    }

    @Override
    protected void init() {
        buttonList.clear();
        children().clear();
        int buttonWidth = Math.min(150, Math.max(80, width / 2 - 12));
        int buttonY = height / 2 + 40;
        addButton(ButtonBuilder.builder(new TextComponentTranslation("gui.yes"), button -> {
            PlatformNetworking.sendToServer(new TaskHistoryPayload(false, true));
            minecraft.displayGuiScreen(null);
        }).bounds(width / 2 - buttonWidth - 4, buttonY, buttonWidth, 20).build());
        addButton(ButtonBuilder.builder(new TextComponentTranslation("gui.no"), button ->
                minecraft.displayGuiScreen(parent))
                .bounds(width / 2 + 4, buttonY, buttonWidth, 20).build());
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTick) {
        renderBackground();
        super.render(mouseX, mouseY, partialTick);
        drawCenteredString(font, LegacyText.string(title), width / 2, height / 2 - 40, 0xFFFFFFFF);
        List<String> lines = font.listFormattedStringToWidth(
                LegacyText.string(message), Math.max(80, width - 40));
        int y = height / 2 - 18;
        for (String line : lines) {
            drawCenteredString(font, line, width / 2, y, 0xFFA0A0A0);
            y += 12;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }
}
