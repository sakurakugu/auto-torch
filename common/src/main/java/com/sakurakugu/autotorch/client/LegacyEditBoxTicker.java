package com.sakurakugu.autotorch.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

/** 1.14.4-1.19.2 补齐输入框闪烁，并清理旧版点击分发残留的输入框焦点。 */
final class LegacyEditBoxTicker {
    private LegacyEditBoxTicker() {
    }

    /** 推进可见输入框的闪烁帧，并清除已失去界面焦点但尚未还原标记的旧输入框。 */
    static void tick(Screen screen) {
        GuiEventListener focused = screen.getFocused();
        for (GuiEventListener child : screen.children()) {
            if (child instanceof EditBox) {
                EditBox input = (EditBox) child;
                // 旧版点击事件命中新输入框后会提前结束，排在后面的旧输入框无法自行失焦。
                if (input.isFocused() && child != focused) {
                    input.setFocus(false);
                }
                if (input.isVisible()) {
                    input.tick();
                }
            }
        }
    }
}
