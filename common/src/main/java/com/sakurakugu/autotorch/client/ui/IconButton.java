package com.sakurakugu.autotorch.client.ui;

import com.sakurakugu.autotorch.client.LegacyText;
import com.sakurakugu.autotorch.client.LegacyTooltips;
import java.util.function.IntSupplier;
import com.sakurakugu.autotorch.client.Button;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.ResourceLocation;

/** 图标保留操作名称、悬停提示和键盘焦点反馈。 */
public final class IconButton extends Button {
    private static final ResourceLocation BUTTON = new ResourceLocation("minecraft", "widget/button");
    private static final ResourceLocation BUTTON_HIGHLIGHTED = new ResourceLocation("minecraft", "widget/button_highlighted");
    private static final ResourceLocation BUTTON_DISABLED = new ResourceLocation("minecraft", "widget/button_disabled");
    private final PixelGlyph glyph;
    /** 图标颜色，默认白色；配置页的保存按钮用它表示未保存和刚保存两种状态。 */
    private IntSupplier glyphColor = () -> 0xFFFFFFFF;

    public IconButton(int x, int y, int width, int height, PixelGlyph glyph, ITextComponent action, OnPress onPress) {
        super(x, y, width, height, LegacyText.string(action), onPress);
        this.glyph = glyph;
        LegacyTooltips.set(this, action);
    }

    /** 图标颜色在每帧绘制时求值，便于按未保存、刚保存等状态变色。 */
    public IconButton setGlyphColor(IntSupplier color) {
        glyphColor = color;
        return this;
    }

    @Override
    public void renderButton(int mouseX, int mouseY, float partialTick) {
        // 背景、悬停与禁用状态沿用原版按钮，只替换中间的图标。
        ResourceLocation sprite = !active ? BUTTON_DISABLED : (isHovered() || isFocused()) ? BUTTON_HIGHLIGHTED : BUTTON;
        LegacyWidgetSprites.blit(sprite, x, y, getWidth(), height);
        glyph.drawCentered(x, y, getWidth(), height, active ? glyphColor.getAsInt() : 0xFF777777);
    }
}
