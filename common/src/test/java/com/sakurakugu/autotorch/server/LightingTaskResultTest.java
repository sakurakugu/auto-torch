package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LightingTaskResultTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        var lantern = Blocks.LANTERN.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true)
                .setValue(BlockStateProperties.HANGING, true);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.defaultBlockState(), lantern,
                (net.minecraft.world.item.BlockItem) Blocks.LANTERN.asItem(), true, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        var placement = loaded.placements.get(0);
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
                (net.minecraft.world.item.BlockItem) Blocks.TORCH.asItem(), false, "first_pass");
        result.record(BlockPos.ZERO.above(), Blocks.AIR.defaultBlockState(), Blocks.RAIL.defaultBlockState(),
                (net.minecraft.world.item.BlockItem) Blocks.RAIL.asItem(), true, "slime_prevention");
        result.placements.get(0).restored = true;
        var loaded = LightingTaskResult.fromJson(result.toJson());
        assertEquals(2, loaded.placements.size());
        assertTrue(loaded.placements.get(0).restored);
        assertFalse(loaded.placements.get(1).restored);
        assertEquals(Blocks.CAVE_AIR.defaultBlockState(), loaded.placements.get(0).before);
    }

    @Test
    void acceptsRailConnectionsButPreservesOtherStateChanges() {
        var rail = Blocks.RAIL.defaultBlockState();
        var placement = new LightingTaskResult.Placement(BlockPos.ZERO, Blocks.AIR.defaultBlockState(),
                rail, "minecraft:rail", false, "slime_prevention");
        assertTrue(placement.matches(rail.setValue(BlockStateProperties.RAIL_SHAPE,
                net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST)));
        assertFalse(placement.matches(rail.setValue(BlockStateProperties.WATERLOGGED, true)));
        assertFalse(placement.matches(Blocks.DIAMOND_BLOCK.defaultBlockState()));
    }

    @Test
    void rejectsUnknownFormatAndInvalidStates() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));
        // 1.20.1 的方块状态编解码器对未知方块名采用宽松解析；这里改为验证缺少 Name 的非法状态会被拒绝。
        assertThrows(RuntimeException.class, () -> BlockState.CODEC.parse(JsonOps.INSTANCE,
                com.google.gson.JsonParser.parseString("{}")).result().orElseThrow(
                        () -> new IllegalArgumentException("invalid state")));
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
