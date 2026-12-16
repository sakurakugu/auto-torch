package com.sakurakugu.autotorch.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.client.ui.IconButton;
import com.sakurakugu.autotorch.client.ui.PixelGlyph;
import com.sakurakugu.autotorch.client.ui.LegacyWidgetSprites;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.ChatComponentTranslation;
import com.sakurakugu.autotorch.LegacyBiomeIds;

final class BiomeSelectionScreen extends Screen {
    /** 右上角快捷操作按钮之间的间距，与屏幕边缘的 8 像素留白一致。 */
    private static final int ACTION_GAP = 8;
    private final Screen parent;
    private final Consumer<String> changed;
    private final Set<String> excluded;
    /** 默认排除的全部海洋群系，用于计算海洋快捷按钮的三态。 */
    private static final List<String> ALL_OCEANS = UnderwaterLightingRules.parseExcludedBiomes(
            UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES);
    private final java.util.Map<ResourceLocation, net.minecraft.world.biome.BiomeGenBase> availableBiomes = LegacyBiomeIds.all();
    private final List<ResourceLocation> biomes = new ArrayList<>();
    private final List<BiomeButton> cells = new ArrayList<>();
    private List<ResourceLocation> matches = new ArrayList<>();
    private Button previous;
    private Button next;
    private String query = "";
    private String status = "";
    private int page;
    private int cellWidth;

    BiomeSelectionScreen(Screen parent, String current, Consumer<String> changed) {
        super(new ChatComponentTranslation("screen.autotorch.biome_picker_title"));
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
        buttonList.clear();
        children().clear();
        cells.clear();
        if (biomes.isEmpty()) {
            biomes.addAll(availableBiomes.keySet());
            biomes.sort(Comparator.comparing(ResourceLocation::toString));
        }
        int contentWidth = Math.min(322, width - 24);
        int columns = contentWidth >= 322 ? 2 : 1;
        cellWidth = (contentWidth - (columns - 1) * 2) / columns;
        int left = (width - contentWidth) / 2;
        int rows = Math.max(1, (height - 92) / 22);
        EditBox search = new EditBox(font, left, 34, contentWidth, 18, "");
        search.setMaxLength(128);
        search.setValue(query);
        search.setResponder(text -> {
            query = text;
            page = 0;
            refreshPage();
        });
        addButton(search);
        addButton(new IconButton(8, 8, 20, 20, PixelGlyph.BACK,
                new ChatComponentTranslation("screen.autotorch.back"), button -> onClose()));
        IconButton oceanButton = new IconButton(width - 48 - ACTION_GAP, 8, 20, 20, PixelGlyph.WATER,
                new ChatComponentTranslation("screen.autotorch.biome_picker_oceans"), button -> {
            if (excluded.containsAll(ALL_OCEANS)) {
                excluded.removeAll(ALL_OCEANS);
            } else {
                excluded.addAll(ALL_OCEANS);
            }
            status = "";
            publish();
            refreshPage();
        });
        oceanButton.setGlyphColor(() -> oceanButtonColor());
        addButton(oceanButton);
        addButton(new IconButton(width - 28, 8, 20, 20, PixelGlyph.RESET,
                new ChatComponentTranslation("screen.autotorch.biome_picker_clear"), button -> {
            excluded.clear();
            status = "";
            publish();
            refreshPage();
        }));
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                cells.add(addButton(new BiomeButton(left + column * (cellWidth + 2), 58 + row * 22)));
            }
        }
        previous = addButton(new IconButton(left, height - 30, 20, 20, PixelGlyph.ARROW_LEFT,
                new ChatComponentTranslation("screen.autotorch.previous_page"), button -> changePage(-1)));
        next = addButton(new IconButton(left + contentWidth - 20, height - 30, 20, 20, PixelGlyph.ARROW_RIGHT,
                new ChatComponentTranslation("screen.autotorch.next_page"), button -> changePage(1)));
        refreshPage();
        setInitialFocus(search);
    }

    private int pages() { return Math.max(1, (matches.size() + cells.size() - 1) / cells.size()); }

    private void changePage(int delta) {
        page = Math.max(0, Math.min(pages() - 1, page + delta));
        refreshPage();
    }

    private void refreshPage() {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        matches = biomes.stream().filter(id -> id.toString().contains(needle)
                || biomeName(id).toLowerCase(Locale.ROOT).contains(needle)).collect(Collectors.toList());
        page = Math.min(page, pages() - 1);
        for (int index = 0; index < cells.size(); index++) {
            int source = page * cells.size() + index;
            cells.get(index).setBiome(source < matches.size() ? matches.get(source) : null);
        }
        previous.active = page > 0;
        next.active = page + 1 < pages();
    }

    private String biomeName(ResourceLocation id) {
        return availableBiomes.get(id).biomeName;
    }

    private void publish() { changed.accept(String.join(",", excluded)); }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollY) {
        if (super.mouseScrolled(x, y, scrollY)) return true;
        if (scrollY == 0) return false;
        changePage(scrollY > 0 ? -1 : 1);
        return true;
    }

    @Override
    public void render(int mouseX, int mouseY, float partialTick) {
        renderBackground();
        super.render(mouseX, mouseY, partialTick);
        for (Object child : children()) {
            if (child instanceof EditBox) ((EditBox) child).render(mouseX, mouseY, partialTick);
        }
        drawCenteredString(font, LegacyText.string(title), width / 2, 12, 0xFFFFFFFF);
        drawCenteredString(font, LegacyText.string(new ChatComponentTranslation("screen.autotorch.biome_picker_hint")),
                width / 2, 24, 0xFFB0B0B0);
        String summary = status.isEmpty() ? LegacyText.string(new ChatComponentTranslation(
                "screen.autotorch.biome_picker_page", page + 1, pages(), excluded.size())) : status;
        drawCenteredString(font, summary, width / 2, height - 24, 0xFFE0E0E0);
        if (matches.isEmpty()) drawCenteredString(font, LegacyText.string(new ChatComponentTranslation(
                "screen.autotorch.biome_picker_empty")), width / 2, 62, 0xFFB0B0B0);
        LegacyTooltips.render(this, font, mouseX, mouseY);
    }

    @Override public void onClose() { minecraft.displayGuiScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    private final class BiomeButton extends Button {
        private ResourceLocation biome;
        BiomeButton(int x, int y) {
            super(x, y, cellWidth, 20, "", button -> ((BiomeButton) button).toggle());
        }
        void setBiome(ResourceLocation id) {
            biome = id;
            visible = active = id != null;
            if (id == null) LegacyTooltips.clear(this);
            else LegacyTooltips.set(this, new net.minecraft.util.ChatComponentText(biomeName(id) + "\n" + id));
        }
        private void toggle() {
            if (biome == null) return;
            if (!excluded.remove(biome.toString())) {
                if (excluded.size() >= UnderwaterLightingRules.MAX_EXCLUDED_BIOMES) {
                    status = LegacyText.string(new ChatComponentTranslation("screen.autotorch.biome_picker_full",
                            UnderwaterLightingRules.MAX_EXCLUDED_BIOMES));
                    return;
                }
                excluded.add(biome.toString());
            }
            status = "";
            publish();
        }
        @Override
        public void renderButton(int mouseX, int mouseY, float partialTick) {
            int x = xPosition;
            int y = yPosition;
            boolean marked = biome != null && excluded.contains(biome.toString());
            fill(x, y, x + getWidth() - 1, y + height - 1, isHovered() ? 0xFF666666 : 0xFF303030);
            if (marked) fill(x + 2, y + 2, x + getWidth() - 2, y + height - 2, 0x803A5F8A);
            LegacyWidgetSprites.outline(x, y, getWidth() - 1, height - 1, marked ? 0xFF70A0FF : 0xFF888888);
            LegacyWidgetSprites.outline(x + 4, y + 6, 7, 7, marked ? 0xFF70A0FF : 0xFF888888);
            if (marked) fill(x + 6, y + 8, x + 9, y + 11, 0xFF70A0FF);
            if (biome != null) font.drawString(font.trimStringToWidth(biomeName(biome), getWidth() - 18),
                    x + 15, y + 6, marked ? 0xFFFFFFFF : 0xFFE0E0E0);
        }
    }
}
