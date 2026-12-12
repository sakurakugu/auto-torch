package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UnderwaterLightingRulesTest {
    @Test
    void defaultMaterialIsWaterproofAndTorchesAreRejected() throws ReflectiveOperationException {
        java.lang.reflect.Field minecraftVersion = net.minecraftforge.fml.loading.FMLLoader.class.getDeclaredField("mcVersion");
        minecraftVersion.setAccessible(true);
        minecraftVersion.set(null, "1.13.2");
        java.lang.reflect.Field forgeVersion = net.minecraftforge.fml.loading.FMLLoader.class.getDeclaredField("forgeVersion");
        forgeVersion.setAccessible(true);
        forgeVersion.set(null, "25.0.223");
        net.minecraft.init.Bootstrap.register();
        net.minecraft.item.Item defaultItem = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(
                new net.minecraft.util.ResourceLocation(com.sakurakugu.autotorch.config.ConfigDefinitions.TASK_DEFAULT_UNDERWATER_ITEM.defaultValue()));
        assertTrue(UnderwaterLightingRules.supports(defaultItem));
        assertTrue(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.GLOWSTONE)));
        assertFalse(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.TORCH)));
        assertFalse(UnderwaterLightingRules.supports(net.minecraft.item.Item.getItemFromBlock(net.minecraft.init.Blocks.STONE)));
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
        assertEquals(10, UnderwaterLightingRules.parseExcludedBiomes(UnderwaterLightingRules.DEFAULT_EXCLUDED_BIOMES).size());
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes("bad id"));
        assertThrows(IllegalArgumentException.class, () -> UnderwaterLightingRules.parseExcludedBiomes(String.join(",",
                java.util.stream.IntStream.range(0, 257).mapToObj(index -> "test:biome_" + index).collect(java.util.stream.Collectors.toList()))));
    }
}
