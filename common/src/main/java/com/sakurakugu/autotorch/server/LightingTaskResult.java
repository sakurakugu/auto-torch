package com.sakurakugu.autotorch.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.nbt.INBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.state.IProperty;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.dimension.DimensionType;
import net.minecraftforge.registries.ForgeRegistries;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 最近一次区间任务的变更记录，同时用于导出和恢复原方块。 */
final class LightingTaskResult {
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    final UUID id;
    final String dimension;
    final JsonObject metadata;
    final List<Placement> placements = new ArrayList<>();
    String status = "running";

    LightingTaskResult(WorldServer level, UUID playerId, AreaZone selection, List<AreaZone> exclusions) {
        id = UUID.randomUUID();
        dimension = dimensionId(level);
        metadata = new JsonObject();
        metadata.addProperty("player", playerId.toString());
        metadata.addProperty("startedAt", Instant.now().toString());
        metadata.add("selection", zoneJson(selection));
        JsonArray excluded = new JsonArray();
        for (AreaZone zone : exclusions) {
            excluded.add(zoneJson(zone));
        }
        metadata.add("exclusions", excluded);
    }

    private LightingTaskResult(JsonObject json) {
        if (json.get("formatVersion").getAsInt() != 1) throw new IllegalArgumentException("Unknown result format");
        id = UUID.fromString(json.get("taskId").getAsString());
        dimension = json.get("dimension").getAsString();
        // 旧版 Gson 没有公开的 deepCopy，重新解析一次得到独立副本。
        metadata = new com.google.gson.JsonParser().parse(json.getAsJsonObject("metadata").toString()).getAsJsonObject();
        status = json.get("status").getAsString();
        for (JsonElement element : json.getAsJsonArray("placements")) {
            JsonObject entry = element.getAsJsonObject();
            BlockPos pos = new BlockPos(entry.get("x").getAsInt(), entry.get("y").getAsInt(), entry.get("z").getAsInt());
            Placement placement = new Placement(pos,
                    stateFromJson(entry.getAsJsonObject("before")),
                    stateFromJson(entry.getAsJsonObject("after")),
                    entry.get("item").getAsString(), entry.get("consumed").getAsBoolean(),
                    entry.get("phase").getAsString());
            placement.restored = entry.get("restored").getAsBoolean();
            placements.add(placement);
        }
    }

    static LightingTaskResult fromJson(JsonObject json) { return new LightingTaskResult(json); }

    static String dimensionId(WorldServer level) {
        // 1.13.2 通过混淆名方法获取维度注册名，其他公开 API 没有暴露它。
        return DimensionType.func_212678_a(level.dimension.getType()).toString();
    }

    void record(BlockPos pos, IBlockState before, IBlockState after, ItemBlock item, boolean consumed, String phase) {
        placements.add(new Placement(pos, before, after,
                ForgeRegistries.ITEMS.getKey(item).toString(), consumed, phase));
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("formatVersion", 1);
        json.addProperty("taskId", id.toString());
        json.addProperty("dimension", dimension);
        json.addProperty("status", status);
        json.add("metadata", metadata);
        json.addProperty("placed", placements.size());
        int restoredCount = 0;
        for (Placement placement : placements) {
            if (placement.restored) restoredCount++;
        }
        json.addProperty("restored", restoredCount);
        JsonObject counts = new JsonObject();
        for (Placement placement : placements) {
            counts.addProperty(placement.phase, counts.has(placement.phase)
                    ? counts.get(placement.phase).getAsInt() + 1 : 1);
        }
        json.add("phaseCounts", counts);
        JsonArray entries = new JsonArray();
        for (Placement placement : placements) {
            JsonObject entry = new JsonObject();
            entry.addProperty("x", placement.pos.getX());
            entry.addProperty("y", placement.pos.getY());
            entry.addProperty("z", placement.pos.getZ());
            entry.add("before", stateJson(placement.before));
            entry.add("after", stateJson(placement.after));
            entry.addProperty("item", placement.item);
            entry.addProperty("consumed", placement.consumed);
            entry.addProperty("phase", placement.phase);
            entry.addProperty("restored", placement.restored);
            entries.add(entry);
        }
        json.add("placements", entries);
        return json;
    }

    private static JsonObject zoneJson(AreaZone zone) {
        JsonObject json = new JsonObject();
        json.addProperty("shape", zone.shape().name());
        json.add("first", positionJson(zone.first()));
        json.add("second", positionJson(zone.second()));
        return json;
    }

    private static JsonArray positionJson(BlockPos pos) {
        JsonArray json = new JsonArray();
        json.add(pos.getX());
        json.add(pos.getY());
        json.add(pos.getZ());
        return json;
    }

    /** 把方块状态写成与新版导出一致的 {Name, Properties} JSON。 */
    private static JsonObject stateJson(IBlockState state) {
        return tagToJson(NBTUtil.writeBlockState(state));
    }

    private static JsonObject tagToJson(NBTTagCompound tag) {
        JsonObject json = new JsonObject();
        for (String key : tag.keySet()) {
            INBTBase value = tag.getTag(key);
            if (value instanceof NBTTagCompound) {
                json.add(key, tagToJson((NBTTagCompound) value));
            } else if (value instanceof NBTTagString) {
                json.addProperty(key, ((NBTTagString) value).getString());
            } else {
                throw new IllegalArgumentException("Unsupported block state tag: " + key);
            }
        }
        return json;
    }

    private static IBlockState stateFromJson(JsonObject json) {
        JsonElement name = json.get("Name");
        if (name == null) throw new IllegalArgumentException("Missing block name");
        ResourceLocation id = new ResourceLocation(name.getAsString());
        if (!ForgeRegistries.BLOCKS.containsKey(id)) throw new IllegalArgumentException("Unknown block: " + id);
        return NBTUtil.readBlockState(tagFromJson(json));
    }

    private static NBTTagCompound tagFromJson(JsonObject json) {
        NBTTagCompound tag = new NBTTagCompound();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) {
                tag.setTag(entry.getKey(), tagFromJson(value.getAsJsonObject()));
            } else {
                tag.setString(entry.getKey(), value.getAsString());
            }
        }
        return tag;
    }

    static final class Placement {
        final BlockPos pos;
        final IBlockState before;
        final IBlockState after;
        final String item;
        final boolean consumed;
        final String phase;
        boolean restored;

        Placement(BlockPos pos, IBlockState before, IBlockState after, String item, boolean consumed, String phase) {
            this.pos = pos;
            this.before = before;
            this.after = after;
            this.item = item;
            this.consumed = consumed;
            this.phase = phase;
        }

        boolean matches(IBlockState current) {
            IBlockState expected = after;
            // 铁轨连接形状会随相邻铁轨自动变化，比较时忽略 shape 差异。
            if (expected.getBlock() instanceof BlockRailBase && current.getBlock() == expected.getBlock()) {
                for (IProperty<?> property : expected.getProperties()) {
                    if (property.getName().equals("shape")) {
                        expected = copyProperty(expected, current, property);
                    }
                }
            }
            return expected.equals(current);
        }

        private static <T extends Comparable<T>> IBlockState copyProperty(IBlockState target, IBlockState source,
                IProperty<T> property) {
            return target.with(property, source.get(property));
        }
    }
}
