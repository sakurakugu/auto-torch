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
        // 1.15.2 没有 SharedConstants#tryDetectVersion，Bootstrap 会自行检测版本。
        Bootstrap.bootStrap();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        // 1.15.2 的灯笼还不能含水，改用带含水与开关状态的活板门验证多属性往返。
        BlockState trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true)
                .setValue(BlockStateProperties.OPEN, true);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.defaultBlockState(), trapdoor,
                Blocks.OAK_TRAPDOOR.asItem(), true, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        LightingTaskResult.Placement placement = loaded.placements.get(0);
        assertEquals(new BlockPos(-12, 80, 7), placement.pos);
        assertEquals(Blocks.WATER.defaultBlockState(), placement.before);
        assertEquals(trapdoor, placement.after);
        assertTrue(placement.restored);
        assertTrue(placement.consumed);
        assertEquals("underwater", placement.phase);
        assertEquals("minecraft:oak_trapdoor", placement.item);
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
        // 铁轨没有 WATERLOGGED 属性，用活板门验证其他方块状态的变化仍会被拒绝。
        BlockState trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true);
        LightingTaskResult.Placement trapdoorPlacement = new LightingTaskResult.Placement(BlockPos.ZERO,
                Blocks.WATER.defaultBlockState(), trapdoor, "minecraft:oak_trapdoor", false, "underwater");
        assertTrue(trapdoorPlacement.matches(trapdoor));
        assertFalse(trapdoorPlacement.matches(trapdoor.setValue(BlockStateProperties.WATERLOGGED, false)));
    }

    @Test
    void rejectsUnknownFormatAndInvalidStates() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));

        // 1.15.2 没有 BlockState.CODEC；手工状态解析遇到未知方块时应拒绝损坏的记录。
        LightingTaskResult result = LightingTaskResult.fromJson(resultJson());
        result.record(BlockPos.ZERO, Blocks.AIR.defaultBlockState(), Blocks.TORCH.defaultBlockState(),
                Blocks.TORCH.asItem(), false, "first_pass");
        JsonObject broken = result.toJson();
        broken.getAsJsonArray("placements").get(0).getAsJsonObject().getAsJsonObject("before")
                .addProperty("Name", "missing:unknown");
        assertThrows(RuntimeException.class, () -> LightingTaskResult.fromJson(broken));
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
