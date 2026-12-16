package com.sakurakugu.autotorch.client;

import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.config.ConfigBackend;
import com.sakurakugu.autotorch.config.ConfigDefinitions.BooleanValue;
import com.sakurakugu.autotorch.config.ConfigDefinitions.IntValue;
import com.sakurakugu.autotorch.config.ConfigDefinitions.DoubleValue;
import com.sakurakugu.autotorch.config.ConfigDefinitions.StringValue;
import com.sakurakugu.autotorch.config.ConfigDefinitions.Value;

import java.util.List;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.init.Items;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
// 1.9.4 的 ForgeRegistries 位于 net.minecraftforge.fml.common.registry 包。
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import static com.sakurakugu.autotorch.config.ConfigDefinitions.*;

/** 各加载器共用的客户端配置读写入口。 */
public final class ClientConfig {
    private static ConfigBackend backend = new MemoryConfigBackend();
    private static volatile ClientConfigSnapshot cached = ClientConfigSnapshot.defaults();
    private static volatile ClientConfigSnapshot applied;
    private static volatile ItemCache itemCache;

    private ClientConfig() {
    }

    public static void install(ConfigBackend value) {
        backend = value;
        reload();
    }

    /** Forge 配置在注册后才加载，由加载事件发布第一个快照。 */
    public static void installDeferred(ConfigBackend value) {
        backend = value;
        cached = ClientConfigSnapshot.defaults();
        itemCache = null;
    }

    public static ClientConfigSnapshot snapshot() { return cached; }

    /** 重载可来自文件监听线程；只发布不可变快照，世界状态在客户端 tick 更新。 */
    public static synchronized void reload() {
        cached = ClientConfigSnapshot.load(backend);
        itemCache = null;
    }

    public static void applyPendingReload() {
        ClientConfigSnapshot current = cached;
        if (applied != current) {
            applied = current;
            LightOverlayState.reloadConfig();
            SelectionState.reloadConfig();
        }
    }

    /** 恢复全部客户端配置并立即持久化。 */
    public static void resetDefaults() {
        reset(CLIENT);
    }

    public static void resetNearbyAutoTorchDefaults() {
        resetDefaults(ClientCategory.NEARBY_AUTO_TORCH);
    }

    public static void resetLightOverlayDefaults() {
        resetDefaults(ClientCategory.LIGHT_OVERLAY);
    }

    public static void resetLightingTaskDefaults() {
        resetDefaults(ClientCategory.LIGHTING_TASK);
    }

    public static void resetDefaults(ClientCategory category) {
        reset(category.definitions());
    }

    /** 只恢复一个客户端配置项。 */
    public static void resetDefaults(Value definition) {
        if (!CLIENT.contains(definition)) throw new IllegalArgumentException("Unknown client setting");
        reset(java.util.Arrays.asList(definition));
    }

    /** 只恢复指定 TOML 配置节，未知节名不会触发全部重置。 */
    public static void resetDefaults(String section) {
        List<Value> definitions = CLIENT.stream().filter(value -> value.key().startsWith(section + ".")).collect(java.util.stream.Collectors.toList());
        if (definitions.isEmpty()) throw new IllegalArgumentException("Unknown client section: " + section);
        reset(definitions);
    }

    private static void reset(List<Value> definitions) {
        for (Value definition : definitions) {
            if (definition instanceof BooleanValue) backend.setBoolean(((BooleanValue) definition).key(), ((BooleanValue) definition).defaultValue());
            else if (definition instanceof IntValue) backend.setInt(((IntValue) definition).key(), ((IntValue) definition).defaultValue());
            else if (definition instanceof DoubleValue) backend.setDouble(((DoubleValue) definition).key(), ((DoubleValue) definition).defaultValue());
            else if (definition instanceof StringValue) backend.setString(((StringValue) definition).key(), ((StringValue) definition).defaultValue());
        }
        backend.save();
        reload();
        LightOverlayState.reloadConfig();
        SelectionState.reloadConfig();
    }

    public static Object get(Value definition) {
        return cached.get(definition);
    }

    public static void set(Value definition, String rawValue) {
        try {
            if (definition instanceof BooleanValue) {
                if (!rawValue.equalsIgnoreCase("true") && !rawValue.equalsIgnoreCase("false")) throw new IllegalArgumentException();
                backend.setBoolean(((BooleanValue) definition).key(), Boolean.parseBoolean(rawValue));
            } else if (definition instanceof IntValue) {
                int parsed = Integer.parseInt(rawValue);
                if (!((IntValue) definition).accepts(parsed)) throw new IllegalArgumentException();
                backend.setInt(((IntValue) definition).key(), parsed);
            } else if (definition instanceof DoubleValue) {
                double parsed = Double.parseDouble(rawValue);
                if (!Double.isFinite(parsed) || parsed < ((DoubleValue) definition).minValue() || parsed > ((DoubleValue) definition).maxValue()) throw new IllegalArgumentException();
                backend.setDouble(((DoubleValue) definition).key(), parsed);
            } else if (definition instanceof StringValue) {
                if (!((StringValue) definition).accepts(rawValue)) throw new IllegalArgumentException();
                if (((StringValue) definition) == SELECTION_TOOL_ITEM
                        || ((StringValue) definition) == NEARBY_AUTO_TORCH_ITEM
                        || ((StringValue) definition) == TASK_DEFAULT_PLACEMENT_ITEM
                        || ((StringValue) definition) == TASK_DEFAULT_SLIME_PREVENTION_ITEM
                        || ((StringValue) definition) == TASK_DEFAULT_UNDERWATER_ITEM) {
                    Item item = resolveItem(rawValue);
                    if (item == null || (((StringValue) definition) != SELECTION_TOOL_ITEM && !(item instanceof ItemBlock))) {
                        throw new IllegalArgumentException();
                    }
                }
                if (((StringValue) definition) == TASK_DEFAULT_SLIME_PREVENTION_ITEM
                        && !SlimeSpawnRules.supportsPrevention(resolveItem(rawValue))) {
                    throw new IllegalArgumentException();
                }
                if (definition == TASK_DEFAULT_UNDERWATER_ITEM
                        && !com.sakurakugu.autotorch.UnderwaterLightingRules.supports(resolveItem(rawValue))) {
                    throw new IllegalArgumentException();
                }
                if (definition == TASK_DEFAULT_UNDERWATER_EXCLUDED_BIOMES) {
                    rawValue = String.join(",", com.sakurakugu.autotorch.UnderwaterLightingRules.parseExcludedBiomes(rawValue));
                }
                backend.setString(((StringValue) definition).key(), rawValue);
            }
            backend.save();
            reload();
            if (definition.key().startsWith("lightOverlay.")) LightOverlayState.reloadConfig();
            if (definition.key().startsWith("selectionOverlay.")) SelectionState.reloadConfig();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid value for " + definition.key(), exception);
        }
    }

    public static boolean isNearbyAutoTorchEnabled() { return bool(NEARBY_AUTO_TORCH_ENABLED); }
    public static void setNearbyAutoTorchEnabled(boolean value) { setBool(NEARBY_AUTO_TORCH_ENABLED, value); }
    public static int nearbyAutoTorchThreshold() { return integer(NEARBY_AUTO_TORCH_LIGHT_THRESHOLD); }
    public static void setNearbyAutoTorchThreshold(int value) { setInt(NEARBY_AUTO_TORCH_LIGHT_THRESHOLD, value); }
    public static boolean includesSkyLight() { return bool(NEARBY_AUTO_TORCH_INCLUDE_SKY_LIGHT); }
    public static void setIncludesSkyLight(boolean value) { setBool(NEARBY_AUTO_TORCH_INCLUDE_SKY_LIGHT, value); }
    public static boolean isLightOverlayEnabled() { return bool(LIGHT_OVERLAY_ENABLED); }
    public static void setLightOverlayEnabled(boolean value) { setBool(LIGHT_OVERLAY_ENABLED, value); }
    public static boolean isLightOverlayRenderThrough() { return bool(LIGHT_OVERLAY_RENDER_THROUGH); }
    public static void setLightOverlayRenderThrough(boolean value) { setBool(LIGHT_OVERLAY_RENDER_THROUGH, value); }
    public static boolean rotatesLightOverlayNumbers() { return bool(LIGHT_OVERLAY_NUMBER_ROTATION); }
    public static void setRotatesLightOverlayNumbers(boolean value) { setBool(LIGHT_OVERLAY_NUMBER_ROTATION, value); }
    public static int lightOverlayRange() { return integer(LIGHT_OVERLAY_HORIZONTAL_RANGE); }
    public static void setLightOverlayRange(int value) { setInt(LIGHT_OVERLAY_HORIZONTAL_RANGE, value); }
    public static int lightOverlayDownRange() { return integer(LIGHT_OVERLAY_DOWN_RANGE); }
    public static void setLightOverlayDownRange(int value) { setInt(LIGHT_OVERLAY_DOWN_RANGE, value); }
    public static int lightOverlayUpRange() { return integer(LIGHT_OVERLAY_UP_RANGE); }
    public static void setLightOverlayUpRange(int value) { setInt(LIGHT_OVERLAY_UP_RANGE, value); }
    public static int lightOverlayMode() { return integer(LIGHT_OVERLAY_MODE); }
    public static void setLightOverlayMode(int value) { setInt(LIGHT_OVERLAY_MODE, value); }
    public static boolean detectsSlimes() { return bool(LIGHT_OVERLAY_DETECT_SLIMES); }
    public static void setDetectsSlimes(boolean value) { setBool(LIGHT_OVERLAY_DETECT_SLIMES, value); }
    public static boolean showsSlimeChunkBoundaries() { return bool(LIGHT_OVERLAY_SLIME_CHUNK_BOUNDARIES); }
    public static void setShowsSlimeChunkBoundaries(boolean value) { setBool(LIGHT_OVERLAY_SLIME_CHUNK_BOUNDARIES, value); }
    public static boolean lightsUnderwater() { return bool(TASK_DEFAULT_LIGHT_UNDERWATER); }
    public static boolean shallowUnderwater() { return bool(TASK_DEFAULT_SHALLOW_UNDERWATER); }
    public static String underwaterItemId() { return string(TASK_DEFAULT_UNDERWATER_ITEM); }
    public static java.util.List<String> underwaterExcludedBiomes() {
        return com.sakurakugu.autotorch.UnderwaterLightingRules.parseExcludedBiomes(string(TASK_DEFAULT_UNDERWATER_EXCLUDED_BIOMES));
    }
    public static boolean detectsDrowned() { return bool(LIGHT_OVERLAY_DETECT_DROWNED); }
    public static void setDetectsDrowned(boolean value) { setBool(LIGHT_OVERLAY_DETECT_DROWNED, value); }
    public static boolean isSelectionOverlayEnabled() { return bool(SELECTION_OVERLAY_ENABLED); }
    public static void setSelectionOverlayEnabled(boolean value) { setBool(SELECTION_OVERLAY_ENABLED, value); }
    public static boolean usesSelectionLines() { return bool(SELECTION_OVERLAY_LINES_ONLY); }
    public static void setUsesSelectionLines(boolean value) { setBool(SELECTION_OVERLAY_LINES_ONLY, value); }
    public static boolean usesSmoothSpheres() { return bool(SELECTION_OVERLAY_SMOOTH_SPHERES); }
    public static void setUsesSmoothSpheres(boolean value) { setBool(SELECTION_OVERLAY_SMOOTH_SPHERES, value); }
    public static int defaultMaxTorches() { return integer(TASK_DEFAULT_MAX_TORCHES); }
    public static void setDefaultMaxTorches(int value) { setInt(TASK_DEFAULT_MAX_TORCHES, value); }
    public static boolean preventsSlimes() { return bool(TASK_DEFAULT_PREVENT_SLIMES); }
    public static String slimePreventionItemId() { return string(TASK_DEFAULT_SLIME_PREVENTION_ITEM); }
    public static int defaultMinSpacing() { return integer(TASK_DEFAULT_MIN_SPACING); }
    public static void setDefaultMinSpacing(int value) { setInt(TASK_DEFAULT_MIN_SPACING, value); }
    public static int defaultTaskLightThreshold() { return integer(TASK_DEFAULT_LIGHT_THRESHOLD); }
    public static void setDefaultTaskLightThreshold(int value) { setInt(TASK_DEFAULT_LIGHT_THRESHOLD, value); }
    public static boolean isDefaultIncludeSkyLight() { return bool(TASK_DEFAULT_INCLUDE_SKY_LIGHT); }
    public static void setDefaultIncludeSkyLight(boolean value) { setBool(TASK_DEFAULT_INCLUDE_SKY_LIGHT, value); }
    public static boolean creativeConsumesTorches() { return bool(TASK_DEFAULT_CREATIVE_CONSUMES_TORCHES); }
    public static void setCreativeConsumesTorches(boolean value) { setBool(TASK_DEFAULT_CREATIVE_CONSUMES_TORCHES, value); }
    public static boolean survivalConsumesTorches() { return bool(TASK_DEFAULT_SURVIVAL_CONSUMES_TORCHES); }
    public static void setSurvivalConsumesTorches(boolean value) { setBool(TASK_DEFAULT_SURVIVAL_CONSUMES_TORCHES, value); }
    public static boolean isSelectionToolEnabled() { return bool(SELECTION_TOOL_ENABLED); }
    public static void setSelectionToolEnabled(boolean value) { setBool(SELECTION_TOOL_ENABLED, value); }
    public static boolean isWoodenAxeSelectionEnabled() { return isSelectionToolEnabled(); }
    public static void setWoodenAxeSelectionEnabled(boolean value) { setSelectionToolEnabled(value); }
    public static boolean isDefaultUndergroundOnly() { return !isDefaultIncludeSkyLight(); }
    public static void setDefaultUndergroundOnly(boolean value) { setDefaultIncludeSkyLight(!value); }
    /** 区间插火把界面的转换与互换按钮是否用符号显示；关闭时显示文字。 */
    public static boolean usesSymbolButtons() { return bool(SELECTION_OVERLAY_SYMBOL_BUTTONS); }

    public static int nearbyScanInterval() { return integer(NEARBY_AUTO_TORCH_SCAN_INTERVAL); }
    public static int nearbyDarkConfirmTicks() { return integer(NEARBY_AUTO_TORCH_DARK_CONFIRM); }
    public static int nearbyRetryDelay() { return integer(NEARBY_AUTO_TORCH_RETRY_DELAY); }
    public static int nearbyHorizontalRadius() { return integer(NEARBY_AUTO_TORCH_HORIZONTAL_RADIUS); }
    public static String nearbyItemId() { return string(NEARBY_AUTO_TORCH_ITEM); }
    public static double doubleValue(DoubleValue value) {
        return cached.decimal(value);
    }
    public static String stringValue(StringValue value) { return string(value); }
    public static Item selectionToolItem() {
        return items(cached).selectionTool;
    }
    public static ItemBlock nearbyPlacementItem() {
        return (ItemBlock) items(cached).nearbyPlacement;
    }

    /** 与区间任务实际放置的默认方块状态保持一致；1.9.4 只取方块默认状态的发光值。 */
    public static int taskPlacementLightEmission() {
        return items(cached).taskPlacementLightEmission;
    }

    public static ITextComponent taskPlacementName() {
        Item item = items(cached).taskPlacement;
        return item == null ? new TextComponentString(cached.taskDefaultPlacementItem) : itemName(item);
    }

    public static ITextComponent nearbyPlacementName() {
        return itemName(items(cached).nearbyPlacement);
    }

    private static ITextComponent itemName(Item item) {
        // 1.9.4 的 ItemStack 没有 getHoverName，物品显示名由 getDisplayName 返回字符串。
        return new TextComponentString(new ItemStack(item).getDisplayName());
    }

    private static Item resolveItem(String rawId) {
        if (rawId == null || rawId.trim().isEmpty()) return null;
        try {
            return ForgeRegistries.ITEMS.getValue(new ResourceLocation(rawId));
        } catch (RuntimeException exception) {
            return null;
        }
    }
    public static int intValue(IntValue value) {
        return cached.integer(value);
    }

    private static boolean bool(BooleanValue definition) {
        return cached.bool(definition);
    }

    private static int integer(IntValue definition) {
        return cached.integer(definition);
    }

    private static String string(StringValue definition) {
        return cached.string(definition);
    }

    private static void setBool(BooleanValue definition, boolean value) {
        backend.setBoolean(definition.key(), value);
        backend.save();
        reload();
    }

    private static void setInt(IntValue definition, int value) {
        backend.setInt(definition.key(), value);
        backend.save();
        reload();
    }

    public static ItemBlock nearbyPlacementItem(ClientConfigSnapshot config) {
        return (ItemBlock) items(config).nearbyPlacement;
    }

    private static ItemCache items(ClientConfigSnapshot config) {
        ItemCache current = itemCache;
        if (current == null || current.config != config) {
            // 首次实际交互时注册表已经就绪；之后只在配置变化时重新解析 ID。
            current = new ItemCache(config);
            itemCache = current;
        }
        return current;
    }

    private static final class ItemCache {
        private final ClientConfigSnapshot config;
        private final Item selectionTool;
        private final Item nearbyPlacement;
        private final Item taskPlacement;
        private final int taskPlacementLightEmission;

        private ItemCache(ClientConfigSnapshot config) {
            this.config = config;
            Item tool = resolveItem(config.selectionToolItem);
            selectionTool = tool == null ? Items.WOODEN_AXE : tool;
            Item placement = resolveItem(config.nearbyAutoTorchItem);
            // 1.9.4 没有 Block#asItem()，统一用 Item.getItemFromBlock 取物品形态。
            nearbyPlacement = placement instanceof ItemBlock ? placement : Item.getItemFromBlock(Blocks.TORCH);
            taskPlacement = resolveItem(config.taskDefaultPlacementItem);
            taskPlacementLightEmission = taskPlacement instanceof ItemBlock
                    ? ((ItemBlock) taskPlacement).getBlock().getDefaultState().getLightValue() : 0;
        }
    }

    private static final class MemoryConfigBackend implements ConfigBackend {
        private final java.util.Map<String, Object> values = new java.util.HashMap<>();
        public boolean getBoolean(String key, boolean fallback) { return (boolean) values.getOrDefault(key, fallback); }
        public int getInt(String key, int fallback) { return (int) values.getOrDefault(key, fallback); }
        public double getDouble(String key, double fallback) { return (double) values.getOrDefault(key, fallback); }
        public String getString(String key, String fallback) { return (String) values.getOrDefault(key, fallback); }
        public void setBoolean(String key, boolean value) { values.put(key, value); }
        public void setInt(String key, int value) { values.put(key, value); }
        public void setDouble(String key, double value) { values.put(key, value); }
        public void setString(String key, String value) { values.put(key, value); }
        public void save() { }
    }
}
