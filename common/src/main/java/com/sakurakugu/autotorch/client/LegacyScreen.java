package com.sakurakugu.autotorch.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 1.14.4-1.20.6 的原版界面松开鼠标时只按指针位置找控件，不检查鼠标是否在本界面按下。
 * 点击按钮打开新界面后，同一个松开事件会落到新界面同位置的控件上，
 * 对滑块会额外响一声并意外保存设置。这里只派发本界面按下之后产生的松开事件。
 */
abstract class LegacyScreen extends Screen {
    protected LegacyScreen(Component title) {
        super(title);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (!isDragging()) {
            return false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }
}
