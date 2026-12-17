package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RailShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LightingTaskResultTest {
    @BeforeAll
    static void bootstrap() {
        // 1.16.5 没有 SharedConstants#tryDetectVersion，Bootstrap 会自行检测版本。
        Bootstrap.bootStrap();
        net.minecraft.tags.StaticTags.resetAllToEmpty();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        BlockState lantern = Blocks.LANTERN.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true)
                .setValue(BlockStateProperties.HANGING, true);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.defaultBlockState(), lantern,
                Blocks.LANTERN.asItem(), true, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        LightingTaskResult.Placement placement = loaded.placements.get(0);
        assertEquals(new BlockPos(-12, 80, 7), placement.pos);
        assertEquals(Blocks.WATER.defaultBlockState(), placement.before);
        assertEquals(lantern, placement.after);
        assertTrue(placement.restored);
        assertTrue(placement.consumed);
        assertEquals("underwater", placement.phase);
        assertEquals("minecraft:lantern", placement.item);
        assertEquals(1, loaded.toJson().get("restored").getAsInt());
        assertEquals(result.id, loaded.id);
        assertEquals(result.dimension, loaded.dimension);
    }

    @Test
    void preservesZeroPlacementAndPartialUndoResults() {
        LightingTaskResult result = LightingTaskResult.fromJson(resultJson());
        assertEquals(0, result.toJson().get("placed").getAsInt());
        result.record(BlockPos.ZERO, Blocks.CAVE_AIR.defaultBlockState(), Blocks.TORCH.defaultBlockState(),
                Blocks.TORCH.asItem(), false, "first_pass");
        result.record(BlockPos.ZERO.above(), Blocks.AIR.defaultBlockState(), Blocks.RAIL.defaultBlockState(),
                Blocks.RAIL.asItem(), true, "slime_prevention");
        result.placements.get(0).restored = true;
        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        assertEquals(2, loaded.placements.size());
        assertTrue(loaded.placements.get(0).restored);
        assertFalse(loaded.placements.get(1).restored);
        assertEquals(Blocks.CAVE_AIR.defaultBlockState(), loaded.placements.get(0).before);
    }

    @Test
    void acceptsRailConnectionsButPreservesOtherStateChanges() {
        BlockState rail = Blocks.RAIL.defaultBlockState();
        LightingTaskResult.Placement placement = new LightingTaskResult.Placement(BlockPos.ZERO,
                Blocks.AIR.defaultBlockState(), rail, "minecraft:rail", false, "slime_prevention");
        assertTrue(placement.matches(rail.setValue(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST)));
        assertFalse(placement.matches(Blocks.DIAMOND_BLOCK.defaultBlockState()));
        // 1.16.5 的铁轨没有 WATERLOGGED 属性，用灯笼验证其他方块状态的变化仍会被拒绝。
        BlockState lantern = Blocks.LANTERN.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true);
        LightingTaskResult.Placement lanternPlacement = new LightingTaskResult.Placement(BlockPos.ZERO,
                Blocks.WATER.defaultBlockState(), lantern, "minecraft:lantern", false, "underwater");
        assertTrue(lanternPlacement.matches(lantern));
        assertFalse(lanternPlacement.matches(lantern.setValue(BlockStateProperties.WATERLOGGED, false)));
    }

    @Test
    void rejectsUnknownFormatAndMissingFields() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));
        // 1.16.5 的 BlockState.CODEC 会把未知方块回退成空气而不报错，无法沿用新版对非法状态的断言；
        // 这里改为验证缺失必需字段的损坏记录会被拒绝。
        JsonObject missingTaskId = resultJson();
        missingTaskId.remove("taskId");
        assertThrows(RuntimeException.class, () -> LightingTaskResult.fromJson(missingTaskId));
    }

    private static JsonObject resultJson() {
        JsonObject json = new JsonObject();
        json.addProperty("formatVersion", 1);
        json.addProperty("taskId", UUID.randomUUID().toString());
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("status", "cancelled");
        json.add("metadata", new JsonObject());
        json.add("placements", new JsonArray());
        return json;
    }
}
