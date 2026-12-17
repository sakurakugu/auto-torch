package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LightingTaskResultTest {
    @BeforeAll
    static void bootstrapRegistries() {
        try {
            Bootstrap.register();
        } catch (Throwable ignored) {
            // Forge 开发环境的部分初始化需要 LaunchClassLoader；方块/物品注册表在此之前已完成注册。
        }
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        IBlockState slabTop = Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.TOP);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), Blocks.WATER.getDefaultState(), slabTop,
                (ItemBlock) Item.getItemFromBlock(Blocks.STONE_SLAB), true, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        LightingTaskResult.Placement placement = loaded.placements.get(0);
        assertEquals(new BlockPos(-12, 80, 7), placement.pos);
        assertEquals(Blocks.WATER.getDefaultState(), placement.before);
        assertEquals(slabTop, placement.after);
        assertTrue(placement.restored);
        assertTrue(placement.consumed);
        assertEquals("underwater", placement.phase);
        assertEquals("minecraft:stone_slab", placement.item);
        assertEquals(1, loaded.toJson().get("restored").getAsInt());
        assertEquals(result.id, loaded.id);
        assertEquals(result.dimension, loaded.dimension);
    }

    @Test
    void preservesZeroPlacementAndPartialUndoResults() {
        LightingTaskResult result = LightingTaskResult.fromJson(resultJson());
        assertEquals(0, result.toJson().get("placed").getAsInt());
        result.record(BlockPos.ORIGIN, Blocks.AIR.getDefaultState(), Blocks.TORCH.getDefaultState(),
                (ItemBlock) Item.getItemFromBlock(Blocks.TORCH), false, "first_pass");
        result.record(new BlockPos(0, 1, 0), Blocks.AIR.getDefaultState(), Blocks.RAIL.getDefaultState(),
                (ItemBlock) Item.getItemFromBlock(Blocks.RAIL), true, "slime_prevention");
        result.placements.get(0).restored = true;
        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        assertEquals(2, loaded.placements.size());
        assertTrue(loaded.placements.get(0).restored);
        assertFalse(loaded.placements.get(1).restored);
        assertEquals(Blocks.AIR.getDefaultState(), loaded.placements.get(0).before);
    }

    @Test
    void acceptsRailConnectionsButPreservesOtherStateChanges() {
        IBlockState rail = Blocks.RAIL.getDefaultState();
        LightingTaskResult.Placement placement = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                Blocks.AIR.getDefaultState(), rail, "minecraft:rail", false, "slime_prevention");
        IBlockState eastWest = rail.withProperty(((BlockRailBase) Blocks.RAIL).getShapeProperty(),
                BlockRailBase.EnumRailDirection.EAST_WEST);
        assertTrue(placement.matches(eastWest));
        assertFalse(placement.matches(Blocks.DIAMOND_BLOCK.getDefaultState()));

        LightingTaskResult.Placement slab = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                Blocks.AIR.getDefaultState(), Blocks.STONE_SLAB.getDefaultState(),
                "minecraft:stone_slab", false, "first_pass");
        assertFalse(slab.matches(Blocks.STONE_SLAB.getDefaultState()
                .withProperty(BlockSlab.HALF, BlockSlab.EnumBlockHalf.TOP)));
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
