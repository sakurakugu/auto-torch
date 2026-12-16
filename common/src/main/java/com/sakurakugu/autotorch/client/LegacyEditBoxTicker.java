package com.sakurakugu.autotorch.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

/** 1.14.4-1.20.1 的原版界面不会自动刷新子输入框，统一补齐输入光标闪烁。 */
final class LegacyEditBoxTicker {
    private LegacyEditBoxTicker() {
    }

    /** 推进当前界面中可见输入框的闪烁帧，避免光标停留在常亮状态。 */
    static void tick(Screen screen) {
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox) {
                EditBox input = (EditBox) child;
                if (input.isVisible()) {
                    input.tick();
                }
            }
        }
    }
}
