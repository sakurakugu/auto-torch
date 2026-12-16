package com.sakurakugu.autotorch.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;

/** 旧版物品渲染器不会自行设置 GUI 物品光照，方块模型会因此发暗；这里统一补上光照。 */
public final class ItemIconRenderer {
    private ItemIconRenderer() {
    }

    public static void render(ItemStack stack, int x, int y) {
        if (stack == null) return;
        RenderHelper.enableGUIStandardItemLighting();
        try {
            Minecraft.getInstance().getItemRenderer().renderItemAndEffectIntoGUI(stack, x, y);
        } finally {
            RenderHelper.disableStandardItemLighting();
        }
    }
}
