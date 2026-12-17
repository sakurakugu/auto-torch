package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRail;
import net.minecraft.block.material.Material;
import net.minecraft.item.ItemBlock;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 1.7.10 的原版方块注册表只能在 FML 的 LaunchClassLoader 就绪后填充，单元测试无法注册原版方块，
 * 因此这里用直接构造的方块对象验证不依赖注册表的记录计数与恢复判定逻辑，
 * 并验证损坏记录会被拒绝。真实的注册名往返由游戏内加载后的 Block.blockRegistry 保证。
 */
class LightingTaskResultTest {
    @Test
    void recordsPlacementsAndCountsInExportJson() {
        LightingTaskResult result = LightingTaskResult.fromJson(resultJson());
        assertEquals(0, result.toJson().get("placed").getAsInt());
        Block before = new Block(Material.water) { };
        Block after = new Block(Material.rock) { };
        result.record(new BlockPos(-12, 80, 7), before, 0, after, 8,
                new ItemBlock(after), true, "underwater");
        result.placements.get(0).restored = true;
        result.record(new BlockPos(0, 1, 0), new Block(Material.air) { }, 0,
                new BlockRail() { }, 0, new ItemBlock(new BlockRail() { }), false, "slime_prevention");

        JsonObject json = result.toJson();
        assertEquals(2, json.get("placed").getAsInt());
        assertEquals(1, json.get("restored").getAsInt());
        assertEquals(1, json.getAsJsonObject("phaseCounts").get("underwater").getAsInt());
        assertEquals(1, json.getAsJsonObject("phaseCounts").get("slime_prevention").getAsInt());
        JsonObject first = json.getAsJsonArray("placements").get(0).getAsJsonObject();
        assertEquals(-12, first.get("x").getAsInt());
        assertEquals(80, first.get("y").getAsInt());
        assertEquals(7, first.get("z").getAsInt());
        assertEquals(0, first.getAsJsonObject("before").get("meta").getAsInt());
        assertEquals(8, first.getAsJsonObject("after").get("meta").getAsInt());
        assertTrue(first.get("consumed").getAsBoolean());
        assertTrue(first.get("restored").getAsBoolean());
        assertEquals("underwater", first.get("phase").getAsString());
        assertFalse(json.getAsJsonArray("placements").get(1).getAsJsonObject()
                .get("restored").getAsBoolean());
        assertEquals(result.id.toString(), json.get("taskId").getAsString());
        assertEquals(result.dimension, json.get("dimension").getAsInt());
        assertEquals("cancelled", json.get("status").getAsString());
    }

    @Test
    void acceptsRailConnectionsButPreservesOtherStateChanges() {
        Block rail = new BlockRail() { };
        LightingTaskResult.Placement placement = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                new Block(Material.air) { }, 0, rail, 0, "minecraft:rail", false, "slime_prevention");
        // 1.7.10 的铁轨方向保存在元数据里，放好后会随相邻铁轨自动更新。
        assertTrue(placement.matches(rail, 8));
        assertFalse(placement.matches(new Block(Material.rock) { }, 0));

        Block stone = new Block(Material.rock) { };
        LightingTaskResult.Placement slab = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                new Block(Material.air) { }, 0, stone, 0, "minecraft:stone_slab", false, "first_pass");
        assertTrue(slab.matches(stone, 0));
        assertFalse(slab.matches(stone, 8));
    }

    @Test
    void rejectsUnknownFormatAndInvalidStates() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));

        JsonObject invalid = resultJson();
        JsonArray placements = new JsonArray();
        JsonObject entry = new JsonObject();
        entry.addProperty("x", 0);
        entry.addProperty("y", 0);
        entry.addProperty("z", 0);
        JsonObject unknown = new JsonObject();
        unknown.addProperty("block", "missing:unknown");
        unknown.addProperty("meta", 0);
        entry.add("before", unknown);
        entry.add("after", unknown);
        entry.addProperty("item", "minecraft:torch");
        entry.addProperty("consumed", false);
        entry.addProperty("phase", "first_pass");
        entry.addProperty("restored", false);
        placements.add(entry);
        invalid.add("placements", placements);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(invalid));
    }

    private static JsonObject resultJson() {
        JsonObject json = new JsonObject();
        json.addProperty("formatVersion", 1);
        json.addProperty("taskId", UUID.randomUUID().toString());
        json.addProperty("dimension", 0);
        json.addProperty("status", "cancelled");
        json.add("metadata", new JsonObject());
        json.add("placements", new JsonArray());
        return json;
    }
}
