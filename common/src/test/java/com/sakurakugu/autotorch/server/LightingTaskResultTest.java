package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.state.properties.BlockStateProperties;
import net.minecraft.state.properties.RailShape;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LightingTaskResultTest {
    @BeforeAll
    static void bootstrap() throws ReflectiveOperationException {
        // 单独运行本测试时 Forge 尚未初始化，先补齐 FMLLoader 的版本字段再注册原版注册表。
        java.lang.reflect.Field minecraftVersion = net.minecraftforge.fml.loading.FMLLoader.class.getDeclaredField("mcVersion");
        minecraftVersion.setAccessible(true);
        minecraftVersion.set(null, "1.13.2");
        java.lang.reflect.Field forgeVersion = net.minecraftforge.fml.loading.FMLLoader.class.getDeclaredField("forgeVersion");
        forgeVersion.setAccessible(true);
        forgeVersion.set(null, "25.0.223");
        net.minecraft.init.Bootstrap.register();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        IBlockState seaLantern = Blocks.SEA_LANTERN.getDefaultState();
        IBlockState waterlogged = Blocks.STONE_SLAB.getDefaultState()
                .with(BlockStateProperties.WATERLOGGED, Boolean.TRUE);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.getDefaultState(), seaLantern,
                (ItemBlock) Item.getItemFromBlock(Blocks.SEA_LANTERN), true, "underwater");
        result.record(new BlockPos(-12, 81, 7), Blocks.WATER.getDefaultState(), waterlogged,
                (ItemBlock) Item.getItemFromBlock(Blocks.STONE_SLAB), false, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        LightingTaskResult.Placement placement = loaded.placements.get(0);
        assertEquals(new BlockPos(-12, 80, 7), placement.pos);
        assertEquals(Blocks.WATER.getDefaultState(), placement.before);
        assertEquals(seaLantern, placement.after);
        assertTrue(placement.restored);
        assertTrue(placement.consumed);
        assertEquals("underwater", placement.phase);
        assertEquals("minecraft:sea_lantern", placement.item);
        LightingTaskResult.Placement waterloggedPlacement = loaded.placements.get(1);
        assertEquals(Blocks.WATER.getDefaultState(), waterloggedPlacement.before);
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
        result.record(BlockPos.ORIGIN, Blocks.CAVE_AIR.getDefaultState(), Blocks.TORCH.getDefaultState(),
                (ItemBlock) Item.getItemFromBlock(Blocks.TORCH), false, "first_pass");
        result.record(BlockPos.ORIGIN.up(), Blocks.AIR.getDefaultState(), Blocks.RAIL.getDefaultState(),
                (ItemBlock) Item.getItemFromBlock(Blocks.RAIL), true, "slime_prevention");
        result.placements.get(0).restored = true;
        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        assertEquals(2, loaded.placements.size());
        assertTrue(loaded.placements.get(0).restored);
        assertFalse(loaded.placements.get(1).restored);
        assertEquals(Blocks.CAVE_AIR.getDefaultState(), loaded.placements.get(0).before);
    }

    @Test
    void acceptsRailConnectionsButPreservesOtherStateChanges() {
        IBlockState rail = Blocks.RAIL.getDefaultState();
        LightingTaskResult.Placement placement = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                Blocks.AIR.getDefaultState(), rail, "minecraft:rail", false, "slime_prevention");
        assertTrue(placement.matches(rail.with(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST)));
        assertFalse(placement.matches(Blocks.DIAMOND_BLOCK.getDefaultState()));

        IBlockState stairs = Blocks.OAK_STAIRS.getDefaultState()
                .with(BlockStateProperties.WATERLOGGED, Boolean.TRUE);
        LightingTaskResult.Placement stairsPlacement = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                Blocks.WATER.getDefaultState(), stairs, "minecraft:oak_stairs", false, "underwater");
        assertFalse(stairsPlacement.matches(stairs.with(BlockStateProperties.WATERLOGGED, Boolean.FALSE)));
    }

    @Test
    void rejectsUnknownFormatAndInvalidStates() {
        JsonObject source = resultJson();
        source.addProperty("formatVersion", 2);
        assertThrows(IllegalArgumentException.class, () -> LightingTaskResult.fromJson(source));

        LightingTaskResult valid = LightingTaskResult.fromJson(resultJson());
        valid.record(BlockPos.ORIGIN, Blocks.AIR.getDefaultState(), Blocks.TORCH.getDefaultState(),
                (ItemBlock) Item.getItemFromBlock(Blocks.TORCH), false, "first_pass");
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
