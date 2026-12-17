package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.BlockItem;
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
        // 1.14.4 没有 SharedConstants#tryDetectVersion，Bootstrap 会自行检测版本。
        Bootstrap.bootStrap();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        // 1.14.4 的灯笼不含 waterlogged 属性，改用可以含水的台阶验证含水状态往返。
        BlockState lantern = Blocks.LANTERN.defaultBlockState()
                .setValue(BlockStateProperties.HANGING, true);
        BlockState waterlogged = Blocks.STONE_SLAB.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.defaultBlockState(), lantern,
                (BlockItem) Blocks.LANTERN.asItem(), true, "underwater");
        result.record(new BlockPos(-12, 81, 7), Blocks.WATER.defaultBlockState(), waterlogged,
                (BlockItem) Blocks.STONE_SLAB.asItem(), false, "underwater");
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
        LightingTaskResult.Placement waterloggedPlacement = loaded.placements.get(1);
        assertEquals(Blocks.WATER.defaultBlockState(), waterloggedPlacement.before);
        assertEquals(waterlogged, waterloggedPlacement.after);
        assertEquals("minecraft:stone_slab", waterloggedPlacement.item);
        assertEquals(1, loaded.toJson().get("restored").getAsInt());
        assertEquals(result.id, loaded.id);
        assertEquals(result.dimension, loaded.dimension);
    }

    @Test
    void preservesZeroPlacementAndPartialUndoResults() {
        LightingTaskResult result = LightingTaskResult.fromJson(resultJson());
        assertEquals(0, result.toJson().get("placed").getAsInt());
        result.record(BlockPos.ZERO, Blocks.CAVE_AIR.defaultBlockState(), Blocks.TORCH.defaultBlockState(),
                (BlockItem) Blocks.TORCH.asItem(), false, "first_pass");
        result.record(BlockPos.ZERO.above(), Blocks.AIR.defaultBlockState(), Blocks.RAIL.defaultBlockState(),
                (BlockItem) Blocks.RAIL.asItem(), true, "slime_prevention");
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

        BlockState lantern = Blocks.LANTERN.defaultBlockState()
                .setValue(BlockStateProperties.HANGING, true);
        LightingTaskResult.Placement lanternPlacement = new LightingTaskResult.Placement(BlockPos.ZERO,
                Blocks.AIR.defaultBlockState(), lantern, "minecraft:lantern", false, "first_pass");
        assertFalse(lanternPlacement.matches(lantern.setValue(BlockStateProperties.HANGING, false)));

        BlockState slab = Blocks.STONE_SLAB.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true);
        LightingTaskResult.Placement slabPlacement = new LightingTaskResult.Placement(BlockPos.ZERO,
                Blocks.WATER.defaultBlockState(), slab, "minecraft:stone_slab", false, "underwater");
        assertFalse(slabPlacement.matches(slab.setValue(BlockStateProperties.WATERLOGGED, false)));
    }

    @Test
    void rejectsUnknownFormatAndInvalidStates() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));

        LightingTaskResult valid = LightingTaskResult.fromJson(resultJson());
        valid.record(BlockPos.ZERO, Blocks.AIR.defaultBlockState(), Blocks.TORCH.defaultBlockState(),
                (BlockItem) Blocks.TORCH.asItem(), false, "first_pass");
        JsonObject invalid = valid.toJson();
        JsonObject entry = invalid.getAsJsonArray("placements").get(0).getAsJsonObject();
        JsonObject before = entry.getAsJsonObject("before");
        before.addProperty("Name", "missing:unknown");
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(invalid));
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
