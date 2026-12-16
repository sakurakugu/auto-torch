package com.sakurakugu.autotorch.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.item.ItemStack;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/** 1.7.10 的物品图标渲染需要显式传入字体与纹理管理器，并自行开启 GUI 物品光照。 */
public final class ItemIconRenderer {
    private static final RenderItem RENDER_ITEM = new RenderItem();

    private ItemIconRenderer() {
    }

    public static void render(ItemStack stack, int x, int y) {
        if (stack == null) return;
        Minecraft minecraft = Minecraft.getMinecraft();
        float previousBrightnessX = OpenGlHelper.lastBrightnessX;
        float previousBrightnessY = OpenGlHelper.lastBrightnessY;
        RenderHelper.enableGUIStandardItemLighting();
        // 1.7.10 的方块图标还会受法线缩放和 lightmap 影响，要像原版容器界面一样一并设置。
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
        try {
            RENDER_ITEM.renderItemAndEffectIntoGUI(
                    minecraft.fontRenderer, minecraft.getTextureManager(), stack, x, y);
        } finally {
            RenderHelper.disableStandardItemLighting();
            GL11.glDisable(GL12.GL_RESCALE_NORMAL);
            GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, previousBrightnessX, previousBrightnessY);
        }
    }

    /** 与新版 RenderItem#zLevel 对应的绘制深度，供弹出层抬高图标使用。 */
    public static float zLevel() {
        return RENDER_ITEM.zLevel;
    }

    public static void setZLevel(float zLevel) {
        RENDER_ITEM.zLevel = zLevel;
    }
}
