package com.sakurakugu.autotorch.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.ItemBlock;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTUtil;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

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
        exclusions.forEach(zone -> excluded.add(zoneJson(zone)));
        metadata.add("exclusions", excluded);
    }

    private LightingTaskResult(JsonObject json) {
        if (json.get("formatVersion").getAsInt() != 1) throw new IllegalArgumentException("Unknown result format");
        id = UUID.fromString(json.get("taskId").getAsString());
        dimension = json.get("dimension").getAsString();
        metadata = json.getAsJsonObject("metadata");
        status = json.get("status").getAsString();
        for (JsonElement element : json.getAsJsonArray("placements")) {
            JsonObject entry = element.getAsJsonObject();
            BlockPos pos = new BlockPos(entry.get("x").getAsInt(), entry.get("y").getAsInt(), entry.get("z").getAsInt());
            Placement placement = new Placement(pos,
                    parseState(entry.get("before")), parseState(entry.get("after")),
                    entry.get("item").getAsString(), entry.get("consumed").getAsBoolean(),
                    entry.get("phase").getAsString());
            placement.restored = entry.get("restored").getAsBoolean();
            placements.add(placement);
        }
    }

    static LightingTaskResult fromJson(JsonObject json) { return new LightingTaskResult(json); }

    /** 旧版以维度类型名作标识；原版维度补上 minecraft 命名空间，与新版导出格式保持一致。 */
    static String dimensionId(World world) {
        String name = world.provider.getDimensionType().getName();
        return name.indexOf(':') >= 0 ? name : "minecraft:" + name;
    }

    void record(BlockPos pos, IBlockState before, IBlockState after, ItemBlock item, boolean consumed, String phase) {
        placements.add(new Placement(pos.toImmutable(), before, after,
                net.minecraft.item.Item.REGISTRY.getNameForObject(item).toString(), consumed, phase));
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
        for (Placement placement : placements) if (placement.restored) restoredCount++;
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

    /** 1.12.2 没有 BlockState 的 DataFixerUpper 编解码器，用 NBTUtil 生成同构的 Name/Properties JSON。 */
    private static JsonObject stateJson(IBlockState state) {
        NBTTagCompound tag = NBTUtil.writeBlockState(new NBTTagCompound(), state);
        JsonObject json = new JsonObject();
        json.addProperty("Name", tag.getString("Name"));
        if (tag.hasKey("Properties", 10)) {
            JsonObject properties = new JsonObject();
            NBTTagCompound source = tag.getCompoundTag("Properties");
            for (String key : source.getKeySet()) {
                properties.addProperty(key, source.getString(key));
            }
            json.add("Properties", properties);
        }
        return json;
    }

    private static IBlockState parseState(JsonElement element) {
        if (element == null || !element.isJsonObject()) throw new IllegalArgumentException("Invalid block state");
        JsonObject json = element.getAsJsonObject();
        if (!json.has("Name")) throw new IllegalArgumentException("Missing block state name");
        String name = json.get("Name").getAsString();
        ResourceLocation id;
        try {
            id = new ResourceLocation(name);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid block state name: " + name);
        }
        if (!net.minecraft.block.Block.REGISTRY.containsKey(id)) {
            throw new IllegalArgumentException("Unknown block state: " + name);
        }
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("Name", name);
        if (json.has("Properties") && json.get("Properties").isJsonObject()) {
            NBTTagCompound properties = new NBTTagCompound();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("Properties").entrySet()) {
                properties.setString(entry.getKey(), entry.getValue().getAsString());
            }
            tag.setTag("Properties", properties);
        }
        return NBTUtil.readBlockState(tag);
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
        json.add(new JsonPrimitive(pos.getX()));
        json.add(new JsonPrimitive(pos.getY()));
        json.add(new JsonPrimitive(pos.getZ()));
        return json;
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
            // 铁轨放置后可能被相邻方块改写转向，连接形状变化不应阻止撤回。
            if (expected.getBlock() instanceof BlockRailBase && current.getBlock() == expected.getBlock()) {
                IProperty<?> shape = ((BlockRailBase) expected.getBlock()).getShapeProperty();
                if (shape != null) expected = copyProperty(expected, current, shape);
            }
            return expected.equals(current);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static IBlockState copyProperty(IBlockState target, IBlockState source, IProperty property) {
            return target.withProperty(property, (Comparable) source.getValue(property));
        }
    }
}