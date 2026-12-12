package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UnderwaterLightingRulesTest {
    @Test
    void defaultMaterialIsWaterproofAndTorchesAreRejected() {
        net.minecraft.init.Bootstrap.register();
        net.minecraft.item.Item defaultItem = net.minecraft.item.Item.getByNameOrId(
                com.sakurakugu.autotorch.config.ConfigDefinitions.TASK_DEFAULT_UNDERWATER_ITEM.defaultValue());
        assertTrue(UnderwaterLightingRules.supports(defaultItem));
        assertTrue(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.glowstone)));
        assertFalse(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.torch)));
        assertFalse(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.stone)));
        assertEquals("minecraft:ocean", LegacyBiomeIds.idOf(net.minecraft.world.biome.BiomeGenBase.ocean).toString());
        assertEquals("minecraft:deep_ocean", LegacyBiomeIds.idOf(net.minecraft.world.biome.BiomeGenBase.deepOcean).toString());
        assertEquals("minecraft:frozen_ocean", LegacyBiomeIds.idOf(net.minecraft.world.biome.BiomeGenBase.frozenOcean).toString());
    }

    @Test
    void surfacePlacementsSinkWhenWaterContinuesBelow() {
        BlockPos surface = new BlockPos(3, 62, 7);
        Set<BlockPos> water = new HashSet<>(Arrays.asList(surface, surface.down(), surface.down(2)));
        assertEquals(surface.down(), UnderwaterLightingRules.submergedPlacement(surface, water::contains, pos -> !water.contains(pos)));
        assertEquals(surface.down(), UnderwaterLightingRules.submergedPlacement(surface.down(), water::contains, pos -> !water.contains(pos)));
        Set<BlockPos> shallow = Collections.singleton(surface);
        assertEquals(surface, UnderwaterLightingRules.submergedPlacement(surface, shallow::contains, pos -> !shallow.contains(pos)));
    }

    @Test
    void biomeExclusionsValidateCountAndNormalizeNamespaces() {
        assertEquals(Collections.emptyList(), UnderwaterLightingRules.parseExcludedBiomes(" , "));
        assertEquals(Arrays.asList("minecraft:river", "example:lake"),
                UnderwaterLightingRules.parseExcludedBiomes(" river,example:lake,minecraft:river "));
        assertEquals(3, UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES).size());
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes("bad id"));
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes(String.join(",",
                java.util.stream.IntStream.range(0, 257).mapToObj(index -> "test:biome_" + index).collect(java.util.stream.Collectors.toList()))));
    }
}
