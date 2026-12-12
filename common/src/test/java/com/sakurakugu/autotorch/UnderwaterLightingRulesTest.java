package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UnderwaterLightingRulesTest {
    @BeforeAll
    static void bootstrap() {
        Bootstrap.bootStrap();
    }

    @Test
    void supportsWaterproofLightSourcesAndRejectsOrdinaryTorches() {
        for (Item item : Arrays.asList(Items.SEA_LANTERN, Items.GLOWSTONE,
                Items.JACK_O_LANTERN)) {
            assertTrue(UnderwaterLightingRules.supports(item), item.toString());
        }
        for (Item item : Arrays.asList(Items.TORCH, Items.REDSTONE_TORCH,
                Items.STONE, Items.STICK, Items.REDSTONE_LAMP, Items.CAMPFIRE, Items.LANTERN)) {
            assertFalse(UnderwaterLightingRules.supports(item), item.toString());
        }
    }

    @Test
    void defaultMaterialSupportsUnderwaterLighting() {
        Item item = Registry.ITEM.get(new ResourceLocation(ConfigDefinitions.TASK_DEFAULT_UNDERWATER_ITEM.defaultValueText()));
        assertTrue(UnderwaterLightingRules.supports(item));
        BlockState state = UnderwaterLightingRules.placementState((BlockItem) item);
        assertEquals(15, state.getLightEmission());
    }

    @Test
    void surfacePlacementsSinkWhenWaterContinuesBelow() {
        BlockPos surface = new BlockPos(3, 62, 7);
        java.util.Set<BlockPos> water = new HashSet<>(Arrays.asList(surface, surface.below(), surface.below(2)));
        java.util.function.Predicate<BlockPos> isWater = water::contains;
        java.util.function.Predicate<BlockPos> isAir = pos -> !isWater.test(pos);

        // 水面上方是空气，且下方仍是水：下沉一格
        assertEquals(surface.below(), UnderwaterLightingRules.submergedPlacement(surface, isWater, isAir));
        // 已经没入水中：保持原位
        assertEquals(surface.below(), UnderwaterLightingRules.submergedPlacement(surface.below(), isWater, isAir));
        // 只剩一层水：无处可沉，保持原位
        BlockPos shallow = new BlockPos(20, 62, 20);
        java.util.Set<BlockPos> shallowWater = Collections.singleton(shallow);
        assertEquals(shallow, UnderwaterLightingRules.submergedPlacement(shallow,
                shallowWater::contains, pos -> !shallowWater.contains(pos)));
        // 非水方块不参与下沉
        assertFalse(water.contains(surface.above()));
    }

    @Test
    void biomeExclusionsSupportEmptyValuesWhitespaceAndNamespaces() {
        assertEquals(Collections.emptyList(), UnderwaterLightingRules.parseExcludedBiomes(" , "));
        assertEquals(Arrays.asList("minecraft:river", "example:lake"),
                UnderwaterLightingRules.parseExcludedBiomes(" river,example:lake,minecraft:river "));
        assertEquals(10, UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES).size());
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes("bad id"));
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes(
                String.join(",", java.util.stream.IntStream.range(0, 257).mapToObj(index -> "test:biome_" + index)
                        .collect(java.util.stream.Collectors.toList()))));
    }

    @Test
    void defaultExclusionsCoverRegisteredOceanBiomes() {
        java.util.List<String> excluded = UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES);
        Registry.BIOME.keySet().stream().filter(id -> id.getNamespace().equals("minecraft") && id.getPath().contains("ocean"))
                .forEach(id -> assertTrue(excluded.contains(id.toString()), id.toString()));
    }
}
