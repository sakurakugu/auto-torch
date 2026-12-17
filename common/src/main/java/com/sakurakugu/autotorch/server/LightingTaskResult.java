package com.sakurakugu.autotorch.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.state.BlockState;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
        dimension = level.dimension().location().toString();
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
        metadata = json.getAsJsonObject("metadata").deepCopy();
        status = json.get("status").getAsString();
        for (var element : json.getAsJsonArray("placements")) {
            JsonObject entry = element.getAsJsonObject();
            BlockPos pos = new BlockPos(entry.get("x").getAsInt(), entry.get("y").getAsInt(), entry.get("z").getAsInt());
            Placement placement = new Placement(pos,
                    decodeOrThrow(BlockState.CODEC.parse(JsonOps.INSTANCE, entry.get("before"))),
                    decodeOrThrow(BlockState.CODEC.parse(JsonOps.INSTANCE, entry.get("after"))),
                    entry.get("item").getAsString(), entry.get("consumed").getAsBoolean(),
                    entry.get("phase").getAsString());
            placement.restored = entry.get("restored").getAsBoolean();
            placements.add(placement);
        }
    }

    static LightingTaskResult fromJson(JsonObject json) { return new LightingTaskResult(json); }

    // 1.20.1 的 DataResult 只有带参数的 getOrThrow；这里改用 result() 保持失败即抛的严格语义。
    private static <T> T decodeOrThrow(com.mojang.serialization.DataResult<T> result) {
        return result.result().orElseThrow(() -> new IllegalArgumentException("Failed to decode lighting task result"));
    }

    private static <T> T encodeOrThrow(com.mojang.serialization.DataResult<T> result) {
        return result.result().orElseThrow(() -> new IllegalStateException("Failed to encode lighting task result"));
    }

    void record(BlockPos pos, BlockState before, BlockState after, BlockItem item, boolean consumed, String phase) {
        placements.add(new Placement(pos.immutable(), before, after,
                BuiltInRegistries.ITEM.getKey(item).toString(), consumed, phase));
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("formatVersion", 1);
        json.addProperty("taskId", id.toString());
        json.addProperty("dimension", dimension);
        json.addProperty("status", status);
        json.add("metadata", metadata.deepCopy());
        json.addProperty("placed", placements.size());
        json.addProperty("restored", placements.stream().filter(placement -> placement.restored).count());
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
            entry.add("before", encodeOrThrow(BlockState.CODEC.encodeStart(JsonOps.INSTANCE, placement.before)));
            entry.add("after", encodeOrThrow(BlockState.CODEC.encodeStart(JsonOps.INSTANCE, placement.after)));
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
            if (expected.getBlock() instanceof net.minecraft.world.level.block.BaseRailBlock
                    && current.is(expected.getBlock())) {
                for (var property : expected.getProperties()) {
                    if (property.getName().equals("shape")) {
                        expected = copyProperty(expected, current, property);
                    }
                }
            }
            return expected.equals(current);
        }

        private static <T extends Comparable<T>> BlockState copyProperty(BlockState target, BlockState source,
                net.minecraft.world.level.block.state.properties.Property<T> property) {
            return target.setValue(property, source.getValue(property));
        }
    }
}
