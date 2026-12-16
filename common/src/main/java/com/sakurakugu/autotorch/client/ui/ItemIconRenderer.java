package com.sakurakugu.autotorch.client.ui;

import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/** 旧版物品渲染器不会自行设置 GUI 物品光照，方块模型会因此发暗；这里统一补上光照。 */
public final class ItemIconRenderer {
    private ItemIconRenderer() {
    }

    public static void render(ItemStack stack, int x, int y) {
        if (stack == null) return;
        Lighting.turnOnGui();
        try {
            Minecraft.getInstance().getItemRenderer().renderAndDecorateItem(stack, x, y);
        } finally {
            Lighting.turnOff();
        }
    }
}
