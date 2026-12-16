package com.sakurakugu.autotorch.client.ui;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 多档开关：未选档用镜像倒角的黑框表现凹陷，选中档保留按钮原色，悬停档显示白框。 */
public final class SegmentedSwitchButton extends Button {
    private static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
    private static final Identifier BUTTON_DISABLED = Identifier.withDefaultNamespace("widget/button_disabled");
    private static final Identifier SLIDER = Identifier.withDefaultNamespace("widget/slider");
    // 悬停档位的白色描边。
    private static final int HOVERED_OUTLINE = 0xFFFFFFFF;
    // 档位之间沿用之前的分隔线。
    private static final int SEPARATOR = 0x50000000;
    // 未选档凹陷沿用原版凸起按钮的倒角位置，但翻转明暗：顶部/左侧以半透明阴影压暗，
    // 底部/右侧以半透明灰色提亮；不铺底色，滑动条底图始终作为未选档的背景透出。
    private static final int UNSELECTED_BORDER = 0xFF000000;
    private static final int UNSELECTED_SHADOW = 0x6E0C0C0C;
    private static final int UNSELECTED_HIGHLIGHT = 0x41505050;
    private static final int UNSELECTED_CORNER = 0xFF2C2C2C;
    private static final int UNSELECTED_CORNER_LIGHT = 0xFF303030;
    private static final int UNSELECTED_CORNER_DARK = 0xFF2A2A2A;

    private final List<Component> labels;
    private final IntSupplier selectedIndex;
    private final IntConsumer onSelect;
    private boolean dragging;

    public SegmentedSwitchButton(int x, int y, int width, int height, List<Component> labels,
                                 IntSupplier selectedIndex, IntConsumer onSelect) {
        super(x, y, width, height, joinLabels(labels), ignored -> { }, DEFAULT_NARRATION);
        if (labels.size() < 2) throw new IllegalArgumentException("档位至少需要两个");
        this.labels = List.copyOf(labels);
        this.selectedIndex = selectedIndex;
        this.onSelect = onSelect;
    }

    /** 把所有档位文字拼成读屏描述。 */
    private static Component joinLabels(List<Component> labels) {
        var joined = Component.empty();
        for (int index = 0; index < labels.size(); index++) {
            if (index > 0) joined.append(" / ");
            joined.append(labels.get(index));
        }
        return joined;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX();
        int mouseY = graphics.mouseY();
        // 滑动条背景向外扩展铺满整个控件，外框只保留滑动条自身的一层细边框，不再和按钮外框叠加。
        graphics.blitSprite(GuiPipeline.TEXTURED, SLIDER,
                getX(), getY(), getWidth(), getHeight());

        int selected = selectedIndex.getAsInt();

        // 分隔线上下填满控件内部，不留 1px 空隙；选中档两侧由按钮边框自然分隔。
        for (int index = 1; index < labels.size(); index++) {
            if (index == selected || index - 1 == selected) {
                continue;
            }
            int separatorX = segment(index).left();
            graphics.fill(separatorX, getY() + 1, separatorX + 1, getBottom() - 1, SEPARATOR);
        }

        // 未选档按原版凸起按钮的倒角镜像成凹下样式：保留滑动条底图作背景，
        // 顶部/左侧以半透明阴影压暗，底部两像素/右侧提亮，四角保留过渡色；
        // 相邻未选档共用 1px 黑色边框，与选中档相邻时不重复画边。
        for (int index = 0; index < labels.size(); index++) {
            if (index == selected) continue;
            Segment unselected = segment(index);
            boolean ownLeftBorder = index == 0 || index - 1 != selected;
            boolean ownRightBorder = index == labels.size() - 1;
            int left = unselected.left();
            int right = left + unselected.width();
            int topY = getY();
            int bottomY = getBottom();
            int shadowX = left + (ownLeftBorder ? 1 : 0);
            int highlightX = right - (ownRightBorder ? 2 : 1);
            graphics.fill(shadowX, topY + 1, highlightX, topY + 2, UNSELECTED_SHADOW);
            graphics.fill(shadowX, topY + 2, shadowX + 1, bottomY - 3, UNSELECTED_SHADOW);
            graphics.fill(highlightX, topY + 2, highlightX + 1, bottomY - 1, UNSELECTED_HIGHLIGHT);
            graphics.fill(shadowX + 1, bottomY - 3, highlightX + 1, bottomY - 1, UNSELECTED_HIGHLIGHT);
            graphics.fill(highlightX, topY + 1, highlightX + 1, topY + 2, UNSELECTED_CORNER);
            graphics.fill(shadowX, bottomY - 3, shadowX + 1, bottomY - 2, UNSELECTED_CORNER_LIGHT);
            graphics.fill(shadowX, bottomY - 2, shadowX + 1, bottomY - 1, UNSELECTED_CORNER_DARK);
            graphics.fill(left, topY, right, topY + 1, UNSELECTED_BORDER);
            graphics.fill(left, bottomY - 1, right, bottomY, UNSELECTED_BORDER);
            if (ownLeftBorder) {
                graphics.fill(left, topY + 1, left + 1, bottomY - 1, UNSELECTED_BORDER);
            }
            if (ownRightBorder) {
                graphics.fill(right - 1, topY + 1, right, bottomY - 1, UNSELECTED_BORDER);
            }
        }

        // 选中档整块重绘原版按钮贴图，始终保持完整按钮样式。
        Segment selectedSegment = segment(selected);
        graphics.blitSprite(GuiPipeline.TEXTURED,
                active ? BUTTON : BUTTON_DISABLED,
                selectedSegment.left(), getY(), selectedSegment.width(), getHeight());

        // 只在鼠标悬停时给指针所在档画白框。
        int hovered = hoveredIndex(mouseX, mouseY);
        if (hovered >= 0) {
            Segment hoveredSegment = segment(hovered);
            graphics.outline(hoveredSegment.left(), getY(),
                    hoveredSegment.width(), getHeight(), HOVERED_OUTLINE);
        }

        var font = Minecraft.getInstance().font;
        for (int index = 0; index < labels.size(); index++) {
            Segment segment = segment(index);
            Component label = labels.get(index);
            int textX = segment.left() + (segment.width() - font.width(label)) / 2;
            graphics.text(font, label, textX, getY() + 6, active ? 0xFFFFFFFF : 0xFFA0A0A0);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!active || event.button() != InputConstants.MOUSE_BUTTON_LEFT
                || !isMouseOver(event.x(), event.y())) {
            return false;
        }
        dragging = true;
        updateSelection(event.x());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!dragging) return false;
        updateSelection(event.x());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return false;
        boolean wasDragging = dragging;
        dragging = false;
        return wasDragging;
    }

    /** 第 index 档的水平范围，各档按数量均分。 */
    private Segment segment(int index) {
        int left = getX() + getWidth() * index / labels.size();
        int right = getX() + getWidth() * (index + 1) / labels.size();
        return new Segment(left, right);
    }

    /** 指针所在的档位下标，未悬停时为 -1。 */
    private int hoveredIndex(int mouseX, int mouseY) {
        return isMouseOver(mouseX, mouseY) ? indexAt(mouseX) : -1;
    }

    /** 按各档左边界定位指针档位，越过左端归入首档、越过右端归入末档。 */
    private int indexAt(double mouseX) {
        for (int index = labels.size() - 1; index > 0; index--) {
            if (mouseX >= segment(index).left()) return index;
        }
        return 0;
    }

    /** 拖动时按指针所在档位直接选档，重复选同一档不触发回调。 */
    private void updateSelection(double mouseX) {
        int index = indexAt(mouseX);
        if (index != selectedIndex.getAsInt()) onSelect.accept(index);
    }

    private record Segment(int left, int right) {
        private int width() {
            return right - left;
        }
    }
}
