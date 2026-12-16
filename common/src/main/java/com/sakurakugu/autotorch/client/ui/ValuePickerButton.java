package com.sakurakugu.autotorch.client.ui;

import com.sakurakugu.autotorch.client.LegacyText;
import com.sakurakugu.autotorch.client.LegacyTooltips;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import com.sakurakugu.autotorch.client.Button;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.ResourceLocation;
import net.minecraft.item.ItemStack;

/** 输入框后的选择按钮：直接显示当前物品或颜色，保留原版按钮的焦点反馈。 */
public final class ValuePickerButton extends Button {
    private final boolean color;
    private final Supplier<String> value;

    public ValuePickerButton(int x, int y, boolean color, Supplier<String> value, OnPress onPress) {
        super(x, y, 20, 20, LegacyText.string(new net.minecraft.util.text.TextComponentTranslation(color
                ? "screen.autotorch.pick_color" : "screen.autotorch.pick_item")), onPress);
        this.color = color;
        this.value = value;
        LegacyTooltips.set(this, new net.minecraft.util.text.TextComponentString(getMessage()));
    }

    @Override
    public void renderButton(int mouseX, int mouseY, float partialTick) {
        String sprite = !active ? "widget/button_disabled"
                : (isHovered() || isFocused()) ? "widget/button_highlighted" : "widget/button";
        LegacyWidgetSprites.blit(new ResourceLocation("minecraft", sprite),
                xPosition, yPosition, getWidth(), height);
        String current = value.get();
        if (color && current.matches("(?i)[0-9a-f]{6}")) {
            fill(xPosition + 4, yPosition + 4, xPosition + 16, yPosition + 16,
                    0xFF000000 | Integer.parseInt(current, 16));
        } else if (!color) {
            ResourceLocation id = null;
            // 旧版非法资源 ID 抛的是 ResourceLocationException，不能只捕获 IllegalArgumentException。
            try { id = new ResourceLocation(current); } catch (RuntimeException ignored) { }
            ItemStack stack = null;
            if (id != null) {
                net.minecraft.item.Item item = ForgeRegistries.ITEMS.getValue(id);
                if (item != null) stack = new ItemStack(item);
            }
            if (stack != null) {
                Minecraft.getMinecraft().getRenderItem().renderItemAndEffectIntoGUI(stack, xPosition + 2, yPosition + 2);
                return;
            }
            PixelGlyph.PENCIL.drawCentered(xPosition, yPosition, getWidth(), height, 0xFFFFFFFF);
        } else {
            PixelGlyph.PENCIL.drawCentered(xPosition, yPosition, getWidth(), height, 0xFFFFFFFF);
        }
    }
}
