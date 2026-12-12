package com.sakurakugu.autotorch;

import java.util.List;

import net.minecraft.SharedConstants;
import net.minecraft.data.BuiltinRegistries;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UnderwaterLightingRulesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void supportsWaterproofLightSourcesAndRejectsOrdinaryTorches() {
        for (var item : List.of(Items.LANTERN, Items.SOUL_LANTERN, Items.SEA_LANTERN, Items.GLOWSTONE,
                Items.JACK_O_LANTERN, Items.SHROOMLIGHT)) {
            assertTrue(UnderwaterLightingRules.supports(item), item.toString());
        }
        for (var item : List.of(Items.TORCH, Items.SOUL_TORCH, Items.REDSTONE_TORCH,
                Items.STONE, Items.STICK, Items.REDSTONE_LAMP, Items.CAMPFIRE, Items.SOUL_CAMPFIRE)) {
            assertFalse(UnderwaterLightingRules.supports(item), item.toString());
        }
    }

    @Test
    void lanternRetainsWaterAndLight() {
        var state = UnderwaterLightingRules.placementState((BlockItem) Items.LANTERN);
        assertTrue(state.getValue(BlockStateProperties.WATERLOGGED));
        assertTrue(state.getFluidState().isSource());
        assertEquals(15, state.getLightEmission());
        assertFalse(state.getValue(BlockStateProperties.HANGING));
    }

    @Test
    void surfacePlacementsSinkWhenWaterContinuesBelow() {
        BlockPos surface = new BlockPos(3, 62, 7);
        java.util.Set<BlockPos> water = java.util.Set.of(surface, surface.below(), surface.below(2));
        java.util.function.Predicate<BlockPos> isWater = water::contains;
        java.util.function.Predicate<BlockPos> isAir = pos -> !isWater.test(pos);

        // 水面上方是空气，且下方仍是水：下沉一格
        assertEquals(surface.below(), UnderwaterLightingRules.submergedPlacement(surface, isWater, isAir));
        // 已经没入水中：保持原位
        assertEquals(surface.below(), UnderwaterLightingRules.submergedPlacement(surface.below(), isWater, isAir));
        // 只剩一层水：无处可沉，保持原位
        BlockPos shallow = new BlockPos(20, 62, 20);
        java.util.Set<BlockPos> shallowWater = java.util.Set.of(shallow);
        assertEquals(shallow, UnderwaterLightingRules.submergedPlacement(shallow,
                shallowWater::contains, pos -> !shallowWater.contains(pos)));
        // 非水方块不参与下沉
        assertFalse(water.contains(surface.above()));
    }

    @Test
    void biomeExclusionsSupportEmptyValuesWhitespaceAndNamespaces() {
        assertEquals(List.of(), UnderwaterLightingRules.parseExcludedBiomes(" , "));
        assertEquals(List.of("minecraft:river", "example:lake"),
                UnderwaterLightingRules.parseExcludedBiomes(" river,example:lake,minecraft:river "));
        assertEquals(10, UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES).size());
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes("bad id"));
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes(
                String.join(",", java.util.stream.IntStream.range(0, 257).mapToObj(index -> "test:biome_" + index).toList())));
    }

    @Test
    void defaultExclusionsCoverRegisteredOceanBiomes() {
        var excluded = UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES);
        BuiltinRegistries.BIOME.keySet().stream().filter(id -> id.getNamespace().equals("minecraft") && id.getPath().contains("ocean"))
                .forEach(id -> assertTrue(excluded.contains(id.toString()), id.toString()));
    }
}
