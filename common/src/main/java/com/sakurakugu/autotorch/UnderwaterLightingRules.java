package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.BlockPos;
import net.minecraft.block.state.IBlockState;

public final class UnderwaterLightingRules {
    public static final int MAX_EXCLUDED_BIOMES = 256;
    public static final String DEFAULT_EXCLUDED_BIOMES = "minecraft:ocean,minecraft:deep_ocean,minecraft:frozen_ocean";

    private UnderwaterLightingRules() { }

    public static boolean supports(Item item) {
        if (!(item instanceof ItemBlock)) return false;
        IBlockState state = placementState((ItemBlock) item);
        return state.getBlock().getLightValue() > 0 && state.getBlock().isFullCube();
    }

    public static IBlockState placementState(ItemBlock item) { return item.getBlock().getDefaultState(); }

    public static BlockPos submergedPlacement(BlockPos pos, Predicate<BlockPos> isWater, Predicate<BlockPos> isAir) {
        if (!isWater.test(pos) || !isAir.test(pos.up())) return pos;
        BlockPos below = pos.down();
        return isWater.test(below) ? below : pos;
    }

    public static List<String> parseExcludedBiomes(String text) {
        List<String> ids = Arrays.stream(text.split(",")).map(String::trim)
                .filter(value -> !value.isEmpty()).distinct().collect(Collectors.toList());
        if (ids.size() > MAX_EXCLUDED_BIOMES || ids.stream().anyMatch(value -> !validBiomeId(value))) {
            throw new IllegalArgumentException("Invalid underwater biome exclusions");
        }
        return ids.stream().map(value -> new ResourceLocation(value).toString()).distinct().collect(Collectors.toList());
    }

    public static boolean validBiomeId(String value) {
        return value.length() <= 256 && value.matches("(?:[a-z0-9_.-]+:)?[a-z0-9/._-]+");
    }
}
