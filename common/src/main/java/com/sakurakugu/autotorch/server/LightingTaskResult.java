package com.sakurakugu.autotorch.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.dimension.DimensionType;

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

    LightingTaskResult(ServerLevel level, UUID playerId, AreaZone selection, List<AreaZone> exclusions) {
        id = UUID.randomUUID();
        dimension = DimensionType.getName(level.getDimension().getType()).toString();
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
        // 1.14.4 自带的 Gson 2.8.0 没有公开的 deepCopy，重新解析一次得到独立副本。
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

    void record(BlockPos pos, BlockState before, BlockState after, BlockItem item, boolean consumed, String phase) {
        placements.add(new Placement(pos.immutable(), before, after,
                Registry.ITEM.getKey(item).toString(), consumed, phase));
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
    private static JsonObject stateJson(BlockState state) {
        return tagToJson(NbtUtils.writeBlockState(state));
    }

    private static JsonObject tagToJson(CompoundTag tag) {
        JsonObject json = new JsonObject();
        for (String key : tag.getAllKeys()) {
            Tag value = tag.get(key);
            if (value instanceof CompoundTag) {
                json.add(key, tagToJson((CompoundTag) value));
            } else if (value instanceof StringTag) {
                json.addProperty(key, value.getAsString());
            } else {
                throw new IllegalArgumentException("Unsupported block state tag: " + key);
            }
        }
        return json;
    }

    private static BlockState stateFromJson(JsonObject json) {
        JsonElement name = json.get("Name");
        if (name == null) throw new IllegalArgumentException("Missing block name");
        ResourceLocation id = new ResourceLocation(name.getAsString());
        if (!Registry.BLOCK.containsKey(id)) throw new IllegalArgumentException("Unknown block: " + id);
        return NbtUtils.readBlockState(tagFromJson(json));
    }

    private static CompoundTag tagFromJson(JsonObject json) {
        CompoundTag tag = new CompoundTag();
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) {
                tag.put(entry.getKey(), tagFromJson(value.getAsJsonObject()));
            } else {
                tag.putString(entry.getKey(), value.getAsString());
            }
        }
        return tag;
    }

    static final class Placement {
        final BlockPos pos;
        final BlockState before;
        final BlockState after;
        final String item;
        final boolean consumed;
        final String phase;
        boolean restored;

        Placement(BlockPos pos, BlockState before, BlockState after, String item, boolean consumed, String phase) {
            this.pos = pos;
            this.before = before;
            this.after = after;
            this.item = item;
            this.consumed = consumed;
            this.phase = phase;
        }

        boolean matches(BlockState current) {
            BlockState expected = after;
            // 铁轨连接形状会随相邻铁轨自动变化，比较时忽略 shape 差异。
            if (expected.getBlock() instanceof BaseRailBlock && current.getBlock() == expected.getBlock()) {
                for (Property<?> property : expected.getValues().keySet()) {
                    if (property.getName().equals("shape")) {
                        expected = copyProperty(expected, current, property);
                    }
                }
            }
            return expected.equals(current);
        }

        private static <T extends Comparable<T>> BlockState copyProperty(BlockState target, BlockState source,
                Property<T> property) {
            return target.setValue(property, source.getValue(property));
        }
    }
}
