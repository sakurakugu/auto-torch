package com.sakurakugu.autotorch.client;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 旧版原版界面会把切换界面后的松开鼠标事件误派发给新界面的控件。 */
class LegacyScreenTest {
    @Test
    void onlyDispatchesReleaseAfterPressOnSameScreen() {
        AtomicInteger releases = new AtomicInteger();
        Screen screen = screenWithReleaseRecorder(releases);

        // 刚打开的新界面没有在本界面按下鼠标，不能把上一个界面的松开事件传下去。
        assertFalse(screen.mouseReleased(1, 1, 0));
        assertEquals(0, releases.get());

        // 鼠标确实在本界面按下后才派发松开事件。
        screen.setDragging(true);
        assertTrue(screen.mouseReleased(1, 1, 0));
        assertEquals(1, releases.get());
        assertFalse(screen.mouseReleased(1, 1, 0));
        assertEquals(1, releases.get());
    }

    private static Screen screenWithReleaseRecorder(AtomicInteger releases) {
        Screen screen = new LegacyScreen(new net.minecraft.network.chat.TextComponent("")) { };
        GuiEventListener child = (GuiEventListener) Proxy.newProxyInstance(
                GuiEventListener.class.getClassLoader(), new Class<?>[] { GuiEventListener.class },
                (proxy, method, args) -> {
                    if ("isMouseOver".equals(method.getName())) {
                        return true;
                    }
                    if ("mouseReleased".equals(method.getName())) {
                        releases.incrementAndGet();
                        return true;
                    }
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) {
                        return false;
                    }
                    if (type == int.class) {
                        return 0;
                    }
                    if (type == long.class) {
                        return 0L;
                    }
                    return null;
                });
        @SuppressWarnings({ "unchecked", "rawtypes" })
        List<GuiEventListener> children = (List) screen.children();
        children.add(child);
        return screen;
    }
}
