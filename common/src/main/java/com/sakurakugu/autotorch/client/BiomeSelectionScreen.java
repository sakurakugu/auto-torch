package com.sakurakugu.autotorch.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.client.ui.IconButton;
import com.sakurakugu.autotorch.client.ui.LegacyWidgetSprites;
import com.sakurakugu.autotorch.client.ui.PixelGlyph;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * 水下补光的群系排除列表：网格内逐项切换是否排除。
 * 每次切换都把结果直接回填到外面的配置输入框，保存沿用配置页自己的保存按钮；
 * 布局、底色和翻页方式沿用物品选择页与滑动条。
 */
final class BiomeSelectionScreen extends LegacyScreen {
    private static final ResourceLocation SLIDER = ResourceLocation.tryParse("widget/slider");
    private static final ResourceLocation SLIDER_HIGHLIGHTED = ResourceLocation.tryParse("widget/slider_highlighted");
    private static final int CELL_WIDTH = 160;
    private static final int CELL_HEIGHT = 20;
    /** 格子之间的间距，两列刚好填满内容宽度。 */
    private static final int CELL_GAP = 2;
    /** 网格在搜索框下方直接开始，快捷操作已经挪到右上角。 */
    private static final int GRID_TOP = 58;
    /** 右上角操作按钮与底部翻页按钮的尺寸。 */
    private static final int BUTTON_SIZE = 20;
    /** 右上角快捷操作按钮之间的间距，与屏幕边缘的 8 像素留白一致。 */
    private static final int ACTION_GAP = 8;
    private static final int MARKED_COLOR = 0xFF70A0FF;
    /** 选中格子的底色，取自双端点滑动条的选中区间。 */
    private static final int MARKED_FILL = 0x803A5F8A;
    private static final int TEXT_COLOR = 0xFFE0E0E0;
    private static final int OUTLINE_COLOR = 0xFF888888;

    private final Screen parent;
    private final Consumer<String> changed;
    private final Set<String> excluded;
    /** 默认排除的全部海洋群系，用于计算海洋快捷按钮的三态。 */
    private static final List<String> ALL_OCEANS = UnderwaterLightingRules.parseExcludedBiomes(
            UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES);
    private final List<ResourceLocation> biomes = new ArrayList<>();
    private final List<BiomeButton> cells = new ArrayList<>();
    /** 当前搜索词下的匹配结果，每次刷新缓存，避免每帧重复查找翻译。 */
    private List<ResourceLocation> matches = List.of();
    private EditBox search;
    private Button previous;
    private Button next;
    private Component status = Component.empty();
    private String query = "";
    private int page;
    private int cellWidth;

    BiomeSelectionScreen(Screen parent, String current, Consumer<String> changed) {
        super(Component.translatable("screen.autotorch.biome_picker_title"));
        this.parent = parent;
        this.changed = changed;
        Set<String> initial;
        try {
            initial = new LinkedHashSet<>(UnderwaterLightingRules.parseExcludedBiomes(current));
        } catch (IllegalArgumentException exception) {
            initial = new LinkedHashSet<>(ClientConfig.underwaterExcludedBiomes());
        }
        excluded = initial;
    }

    /** 海洋快捷按钮的三态颜色：不选灰、半选蓝、全选白。 */
    private int oceanButtonColor() {
        int selected = 0;
        for (String biome : ALL_OCEANS) {
            if (excluded.contains(biome)) selected++;
        }
        if (selected == 0) return 0xFF9A9A9A;
        return selected == ALL_OCEANS.size() ? 0xFFFFFFFF : 0xFF70A0FF;
    }

    @Override
    protected void init() {
        clearWidgets();
        cells.clear();
        if (biomes.isEmpty() && minecraft.level != null) {
            biomes.addAll(minecraft.level.registryAccess().registryOrThrow(Registries.BIOME).keySet());
            biomes.sort(Comparator.comparing(ResourceLocation::toString));
        }
        int contentWidth = Math.min(2 * CELL_WIDTH + CELL_GAP, width - 24);
        int columns = contentWidth >= 2 * CELL_WIDTH + CELL_GAP ? 2 : 1;
        cellWidth = (contentWidth - (columns - 1) * CELL_GAP) / columns;
        int left = (width - contentWidth) / 2;
        int gridRows = Math.max(1, (height - GRID_TOP - 34) / (CELL_HEIGHT + CELL_GAP));

        // 搜索框、左上返回与物品选择页保持一致。
        search = new EditBox(font, left, 34, contentWidth, 18,
                Component.translatable("screen.autotorch.biome_picker_search"));
        search.setMaxLength(128);
        search.setHint(Component.translatable("screen.autotorch.biome_picker_search"));
        search.setValue(query);
        search.setResponder(text -> {
            query = text;
            page = 0;
            refreshPage();
        });
        addRenderableWidget(search);
        addRenderableWidget(new IconButton(8, 8, BUTTON_SIZE, BUTTON_SIZE, PixelGlyph.BACK,
                Component.translatable("screen.autotorch.back"), button -> onClose()));
        // 快捷操作挪到右上角：切换全部海洋、清空排除。
        IconButton oceanButton = new IconButton(width - 8 - BUTTON_SIZE * 2 - ACTION_GAP, 8, BUTTON_SIZE, BUTTON_SIZE,
                PixelGlyph.WATER, Component.translatable("screen.autotorch.biome_picker_oceans"), button -> {
            if (excluded.containsAll(ALL_OCEANS)) {
                excluded.removeAll(ALL_OCEANS);
            } else {
                excluded.addAll(ALL_OCEANS);
            }
            status = Component.empty();
            publish();
            refreshPage();
        });
        oceanButton.setGlyphColor(() -> oceanButtonColor());
        addRenderableWidget(oceanButton);
        addRenderableWidget(new IconButton(width - 8 - BUTTON_SIZE, 8, BUTTON_SIZE, BUTTON_SIZE,
                PixelGlyph.RESET, Component.translatable("screen.autotorch.biome_picker_clear"), button -> {
            excluded.clear();
            status = Component.empty();
            publish();
            refreshPage();
        }));

        for (int row = 0; row < gridRows; row++) {
            for (int column = 0; column < columns; column++) {
                cells.add(addRenderableWidget(new BiomeButton(left + column * (cellWidth + CELL_GAP),
                        GRID_TOP + row * (CELL_HEIGHT + CELL_GAP))));
            }
        }
        previous = addRenderableWidget(new IconButton(left, height - 30, BUTTON_SIZE, BUTTON_SIZE,
                PixelGlyph.ARROW_LEFT, Component.translatable("screen.autotorch.previous_page"),
                button -> changePage(-1)));
        next = addRenderableWidget(new IconButton(left + contentWidth - BUTTON_SIZE, height - 30,
                BUTTON_SIZE, BUTTON_SIZE, PixelGlyph.ARROW_RIGHT,
                Component.translatable("screen.autotorch.next_page"), button -> changePage(1)));
        refreshPage();
        setInitialFocus(search);
    }

    private List<ResourceLocation> filtered() {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        return biomes.stream().filter(id -> needle.isEmpty()
                || id.toString().contains(needle)
                || biomeName(id).getString().toLowerCase(Locale.ROOT).contains(needle)).toList();
    }

    private int pages() {
        return Math.max(1, (matches.size() + cells.size() - 1) / cells.size());
    }

    private void changePage(int delta) {
        page = Math.max(0, Math.min(pages() - 1, page + delta));
        refreshPage();
    }

    private void refreshPage() {
        matches = filtered();
        page = Math.min(page, pages() - 1);
        for (int index = 0; index < cells.size(); index++) {
            int source = page * cells.size() + index;
            cells.get(index).setBiome(source < matches.size() ? matches.get(source) : null);
        }
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    /** 把当前排除结果直接写回外面的配置输入框，由配置页的保存按钮负责落盘。 */
    private void publish() {
        changed.accept(String.join(",", excluded));
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollY) {
        if (super.mouseScrolled(x, y, scrollY)) return true;
        if (scrollY == 0) return false;
        changePage(scrollY > 0 ? -1 : 1);
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        LegacyEditBoxTicker.tick(this);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 12, 0xFFFFFFFF);
        graphics.drawCenteredString(font, Component.translatable("screen.autotorch.biome_picker_hint"),
                width / 2, 24, 0xFFB0B0B0);
        Component summary = status.getString().isEmpty()
                ? Component.translatable("screen.autotorch.biome_picker_page",
                        page + 1, pages(), excluded.size())
                : status;
        graphics.drawCenteredString(font, summary, width / 2, height - 24, 0xFFE0E0E0);
        if (matches.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("screen.autotorch.biome_picker_empty"),
                    width / 2, GRID_TOP + 4, 0xFFB0B0B0);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Component biomeName(ResourceLocation id) {
        return Component.translatableWithFallback("biome." + id.getNamespace() + "." + id.getPath().replace('/', '.'), id.toString());
    }

    /** 网格里的群系格子：沿用滑动条的底纹，选中后盖半透明蓝并换成蓝色描边。 */
    private final class BiomeButton extends Button {
        private ResourceLocation biome;

        BiomeButton(int x, int y) {
            super(x, y, cellWidth, CELL_HEIGHT, Component.empty(), button -> ((BiomeButton) button).toggle(),
                    DEFAULT_NARRATION);
        }

        void setBiome(ResourceLocation id) {
            biome = id;
            visible = active = id != null;
            if (id == null) {
                setTooltip(null);
                return;
            }
            Component name = biomeName(id);
            setMessage(name.copy().append(" (" + id + ")"));
            setTooltip(Tooltip.create(name.copy().append("\n").append(id.toString())));
        }

        private void toggle() {
            if (biome == null) return;
            String id = biome.toString();
            if (!excluded.remove(id)) {
                if (excluded.size() >= UnderwaterLightingRules.MAX_EXCLUDED_BIOMES) {
                    status = Component.translatable("screen.autotorch.biome_picker_full",
                            UnderwaterLightingRules.MAX_EXCLUDED_BIOMES);
                    return;
                }
                excluded.add(id);
            }
            status = Component.empty();
            publish();
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean marked = biome != null && excluded.contains(biome.toString());
            LegacyWidgetSprites.blit(graphics, isHoveredOrFocused() ? SLIDER_HIGHLIGHTED : SLIDER,
                    getX(), getY(), getWidth(), getHeight());
            if (marked) {
                graphics.fill(getX() + 2, getY() + 2, (getX() + getWidth()) - 2, (getY() + getHeight()) - 2, MARKED_FILL);
                graphics.renderOutline(getX(), getY(), getWidth() - 1, getHeight() - 1, MARKED_COLOR);
            }
            // 左侧方形勾选框：未排除是空心方框，排除后填充亮蓝。
            int boxTop = getY() + 6;
            graphics.renderOutline(getX() + 4, boxTop, 7, 7, marked ? MARKED_COLOR : OUTLINE_COLOR);
            if (marked) graphics.fill(getX() + 6, boxTop + 2, getX() + 9, boxTop + 5, MARKED_COLOR);
            if (biome == null) return;
            String name = font.plainSubstrByWidth(biomeName(biome).getString(), getWidth() - 18);
            graphics.drawString(font, name, getX() + 15, getY() + 6, marked ? 0xFFFFFFFF : TEXT_COLOR, false);
        }
    }
}
