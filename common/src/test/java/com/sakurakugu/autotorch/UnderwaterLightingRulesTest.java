package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import com.sakurakugu.autotorch.compat.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UnderwaterLightingRulesTest {
    @Test
    void acceptsGlowingFullBlocksIncludingGlassMaterials() {
        assertEquals("minecraft:glowstone", com.sakurakugu.autotorch.config.ConfigDefinitions.TASK_DEFAULT_UNDERWATER_ITEM.defaultValue());
        net.minecraft.block.Block glowing = new net.minecraft.block.Block(net.minecraft.block.material.Material.glass) { }.setLightLevel(1.0F);
        assertTrue(UnderwaterLightingRules.supports(new net.minecraft.item.ItemBlock(glowing)));
        assertFalse(UnderwaterLightingRules.supports(new net.minecraft.item.ItemBlock(new net.minecraft.block.Block(net.minecraft.block.material.Material.rock) { })));
        assertFalse(UnderwaterLightingRules.supports(new net.minecraft.item.ItemBlock(new net.minecraft.block.BlockTorch() { })));
    }

    @Test
    void surfacePlacementsSinkWhenWaterContinuesBelow() {
        BlockPos surface = new BlockPos(3, 62, 7);
        Set<BlockPos> water = new HashSet<>(Arrays.asList(surface, surface.down(), surface.down().down()));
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
