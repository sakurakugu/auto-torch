package com.sakurakugu.autotorch.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.BlockPos;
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
    final int dimension;
    final JsonObject metadata;
    final List<Placement> placements = new ArrayList<>();
    String status = "running";

    LightingTaskResult(WorldServer level, UUID playerId, AreaZone selection, List<AreaZone> exclusions) {
        id = UUID.randomUUID();
        dimension = level.provider.getDimensionId();
        metadata = new JsonObject();
        metadata.addProperty("player", playerId.toString());
        metadata.addProperty("startedAt", Instant.now().toString());
        metadata.add("selection", zoneJson(selection));
        JsonArray excluded = new JsonArray();
        for (AreaZone zone : exclusions) excluded.add(zoneJson(zone));
        metadata.add("exclusions", excluded);
    }

    private LightingTaskResult(JsonObject json) {
        if (json.get("formatVersion").getAsInt() != 1) throw new IllegalArgumentException("Unknown result format");
        id = UUID.fromString(json.get("taskId").getAsString());
        dimension = json.get("dimension").getAsInt();
        metadata = json.getAsJsonObject("metadata");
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

    void record(BlockPos pos, IBlockState before, IBlockState after, ItemBlock item, boolean consumed, String phase) {
        // 使用原版注册表而不是 ForgeRegistries，单元测试无需启动 Forge 加载器也能构造记录。
        placements.add(new Placement(pos.getImmutable(), before, after,
                Item.itemRegistry.getNameForObject(item).toString(), consumed, phase));
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("formatVersion", 1);
        json.addProperty("taskId", id.toString());
        json.addProperty("dimension", dimension);
        json.addProperty("status", status);
        json.add("metadata", metadata);
        json.addProperty("placed", placements.size());
        int restored = 0;
        for (Placement placement : placements) {
            if (placement.restored) restored++;
        }
        json.addProperty("restored", restored);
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

    private static JsonObject stateJson(IBlockState state) {
        // 旧版没有 BlockState CODEC，用注册名加元数据保存方块状态；这是原版存档本身的表示方式。
        JsonObject json = new JsonObject();
        json.addProperty("block", String.valueOf(Block.blockRegistry.getNameForObject(state.getBlock())));
        json.addProperty("meta", state.getBlock().getMetaFromState(state));
        return json;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static IBlockState stateFromJson(JsonObject json) {
        String name = json.get("block").getAsString();
        Block block = Block.getBlockFromName(name);
        if (block == null) throw new IllegalArgumentException("Unknown block: " + name);
        IBlockState state = block.getStateFromMeta(json.get("meta").getAsInt());
        if (state == null) throw new IllegalArgumentException("Invalid block state: " + name);
        return state;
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
        // 旧版 Gson 的 JsonArray.add 只接受 JsonElement，需要显式包装数值。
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

        @SuppressWarnings({"unchecked", "rawtypes"})
        boolean matches(IBlockState current) {
            if (!after.getBlock().equals(current.getBlock())) return false;
            if (after.getBlock() instanceof BlockRailBase && current.getBlock() instanceof BlockRailBase) {
                // 铁轨放好后会随相邻铁轨自动更新连接方向，忽略 shape 属性，其余状态仍需一致。
                IProperty<?> shape = ((BlockRailBase) after.getBlock()).getShapeProperty();
                for (Map.Entry<IProperty, Comparable> property : after.getProperties().entrySet()) {
                    if (property.getKey().equals(shape)) continue;
                    if (!property.getValue().equals(current.getValue(property.getKey()))) return false;
                }
                return true;
            }
            return after.equals(current);
        }
    }
}
