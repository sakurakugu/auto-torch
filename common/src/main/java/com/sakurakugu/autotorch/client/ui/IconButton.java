package com.sakurakugu.autotorch.client.ui;

import java.util.function.IntSupplier;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 图标保留操作名称、悬停提示和键盘焦点反馈。 */
public final class IconButton extends Button {
    private static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
    private static final Identifier BUTTON_HIGHLIGHTED = Identifier.withDefaultNamespace("widget/button_highlighted");
    private static final Identifier BUTTON_DISABLED = Identifier.withDefaultNamespace("widget/button_disabled");
    private final PixelGlyph glyph;
    /** 图标颜色，默认白色；配置页的保存按钮用它表示未保存和刚保存两种状态。 */
    private IntSupplier glyphColor = () -> 0xFFFFFFFF;

    public IconButton(int x, int y, int width, int height, PixelGlyph glyph, Component action, OnPress onPress) {
        super(x, y, width, height, action, onPress, DEFAULT_NARRATION);
        this.glyph = glyph;
        setTooltip(Tooltip.create(action));
    }

    /** 图标颜色在每帧绘制时求值，便于按未保存、刚保存等状态变色。 */
    public IconButton setGlyphColor(IntSupplier color) {
        glyphColor = color;
        return this;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // 背景、悬停与禁用状态沿用原版按钮，只替换中间的图标。
        Identifier sprite = !active ? BUTTON_DISABLED : isHoveredOrFocused() ? BUTTON_HIGHLIGHTED : BUTTON;
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, getX(), getY(), getWidth(), getHeight());
        glyph.drawCentered(graphics, getX(), getY(), getWidth(), getHeight(), active ? glyphColor.getAsInt() : 0xFF777777);
    }
}
