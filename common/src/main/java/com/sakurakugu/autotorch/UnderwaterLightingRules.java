package com.sakurakugu.autotorch;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class UnderwaterLightingRules {
    public static final int MAX_EXCLUDED_BIOMES = 256;
    public static final String DEFAULT_EXCLUDED_BIOMES = "minecraft:ocean,minecraft:deep_ocean,"
            + "minecraft:cold_ocean,minecraft:deep_cold_ocean,minecraft:frozen_ocean,"
            + "minecraft:deep_frozen_ocean,minecraft:lukewarm_ocean,minecraft:deep_lukewarm_ocean,"
            + "minecraft:warm_ocean,minecraft:deep_warm_ocean";

    private UnderwaterLightingRules() { }

    public static boolean supports(Item item) {
        if (!(item instanceof BlockItem)) return false;
        BlockItem blockItem = (BlockItem) item;
        if (blockItem.getBlock() instanceof CampfireBlock) return false;
        BlockState state = placementState(blockItem);
        return state.getLightEmission() > 0 && (state.hasProperty(BlockStateProperties.WATERLOGGED)
                || Block.isShapeFullBlock(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)));
    }

    public static BlockState placementState(BlockItem item) {
        BlockState state = item.getBlock().defaultBlockState();
        return state.hasProperty(BlockStateProperties.WATERLOGGED)
                ? state.setValue(BlockStateProperties.WATERLOGGED, true) : state;
    }

    /**
     * 水面方块（自身是水且上方是空气）优先下沉一格，避免照明方块半截露在空气中不好看；
     * 只有下方也是水时才会下沉，否则仍留在原位置。
     */
    public static BlockPos submergedPlacement(BlockPos pos, Predicate<BlockPos> isWater, Predicate<BlockPos> isAir) {
        if (!isWater.test(pos) || !isAir.test(pos.above())) return pos;
        BlockPos below = pos.below();
        return isWater.test(below) ? below : pos;
    }

    public static List<String> parseExcludedBiomes(String text) {
        List<String> ids = Arrays.stream(text.split(",")).map(String::trim)
                .filter(value -> !value.isEmpty()).distinct().collect(Collectors.toList());
        if (ids.size() > MAX_EXCLUDED_BIOMES
                || ids.stream().anyMatch(value -> value.length() > 256 || ResourceLocation.tryParse(value) == null)) {
            throw new IllegalArgumentException("Invalid underwater biome exclusions");
        }
        return ids.stream().map(value -> new ResourceLocation(value).toString()).distinct().collect(Collectors.toList());
    }
}
