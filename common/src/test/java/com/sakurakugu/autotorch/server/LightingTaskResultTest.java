package com.sakurakugu.autotorch.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.block.BlockColored;
import net.minecraft.block.BlockRail;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class LightingTaskResultTest {
    @BeforeAll
    static void bootstrap() {
        // 1.12.2 的原版方块/物品注册表需要显式 Bootstrap 才能访问。
        net.minecraft.init.Bootstrap.register();
    }

    @Test
    void roundTripsOriginalWaterAndPlacementProperties() {
        JsonObject source = resultJson();
        IBlockState before = Blocks.WATER.getDefaultState();
        IBlockState after = Blocks.WOOL.getDefaultState().withProperty(BlockColored.COLOR, EnumDyeColor.RED);
        LightingTaskResult result = LightingTaskResult.fromJson(source);
        result.record(new BlockPos(-12, 80, 7), before, after,
                (ItemBlock) Item.getItemFromBlock(Blocks.WOOL), true, "underwater");
        result.placements.get(0).restored = true;

        LightingTaskResult loaded = LightingTaskResult.fromJson(result.toJson());
        LightingTaskResult.Placement placement = loaded.placements.get(0);
        assertEquals(new BlockPos(-12, 80, 7), placement.pos);
        assertEquals(before, placement.before);
        assertEquals(after, placement.after);
        assertTrue(placement.restored);
        assertTrue(placement.consumed);
        assertEquals("underwater", placement.phase);
        assertEquals("minecraft:wool", placement.item);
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
        result.record(BlockPos.ORIGIN.up(), Blocks.AIR.getDefaultState(), Blocks.RAIL.getDefaultState(),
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
        assertTrue(placement.matches(rail.withProperty(BlockRail.SHAPE,
                BlockRailBase.EnumRailDirection.EAST_WEST)));
        assertFalse(placement.matches(Blocks.DIAMOND_BLOCK.getDefaultState()));
        LightingTaskResult.Placement wool = new LightingTaskResult.Placement(BlockPos.ORIGIN,
                Blocks.AIR.getDefaultState(), Blocks.WOOL.getDefaultState(), "minecraft:wool", false, "first_pass");
        assertFalse(wool.matches(Blocks.WOOL.getDefaultState().withProperty(BlockColored.COLOR, EnumDyeColor.BLUE)));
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
        entry.addProperty("y", 64);
        entry.addProperty("z", 0);
        JsonObject before = new JsonObject();
        before.addProperty("Name", "missing:unknown");
        entry.add("before", before);
        JsonObject after = new JsonObject();
        after.addProperty("Name", "minecraft:stone");
        entry.add("after", after);
        entry.addProperty("item", "minecraft:stone");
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
        json.addProperty("dimension", "minecraft:overworld");
        json.addProperty("status", "cancelled");
        json.add("metadata", new JsonObject());
        json.add("placements", new JsonArray());
        return json;
    }
}
