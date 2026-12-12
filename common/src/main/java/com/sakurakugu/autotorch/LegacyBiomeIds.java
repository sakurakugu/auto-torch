package com.sakurakugu.autotorch;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.biome.BiomeGenBase;

public final class LegacyBiomeIds {
    private static final String[] VANILLA_IDS = {
        "ocean", "plains", "desert", "extreme_hills", "forest", "taiga", "swampland", "river",
        "hell", "sky", "frozen_ocean", "frozen_river", "ice_flats", "ice_mountains", "mushroom_island",
        "mushroom_island_shore", "beaches", "desert_hills", "forest_hills", "taiga_hills",
        "smaller_extreme_hills", "jungle", "jungle_hills", "jungle_edge", "deep_ocean", "stone_beach",
        "cold_beach", "birch_forest", "birch_forest_hills", "roofed_forest", "taiga_cold", "taiga_cold_hills",
        "redwood_taiga", "redwood_taiga_hills", "extreme_hills_with_trees", "savanna", "savanna_rock",
        "mesa", "mesa_rock", "mesa_clear_rock"
    };

    private LegacyBiomeIds() { }

    public static ResourceLocation idOf(BiomeGenBase biome) {
        if (biome.biomeID < VANILLA_IDS.length) return new ResourceLocation("minecraft", VANILLA_IDS[biome.biomeID]);
        if (biome.biomeID >= 128 && biome.biomeID < 128 + VANILLA_IDS.length) {
            return new ResourceLocation("minecraft", "mutated_" + VANILLA_IDS[biome.biomeID - 128]);
        }
        String name = biome.biomeName.replaceAll("([a-z])([A-Z])", "$1_$2")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]+", "_");
        return new ResourceLocation("legacy", name + "_" + biome.biomeID);
    }

    public static Map<ResourceLocation, BiomeGenBase> all() {
        Map<ResourceLocation, BiomeGenBase> biomes = new LinkedHashMap<>();
        for (BiomeGenBase biome : BiomeGenBase.getBiomeGenArray()) {
            if (biome != null) biomes.put(idOf(biome), biome);
        }
        return biomes;
    }
}
