package com.sakurakugu.autotorch;

import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.world.EnumLightType;
import net.minecraft.world.biome.Biome;
import net.minecraft.block.state.IBlockState;

/**
 * 光照显示与照明任务共用的溺尸生成规则。
 *
 * <p>连续水柱中只有最高的有效位置会真正生成溺尸，因此显示与补光都只认这一格。
 * 本类只做位置判定，补光与标记共用同一份结论，避免两边规则分叉。
 *
 * <p>1.17 及更早版本的敌对生物在方块光 ≤ 7 时即可生成，因此补光要压到 7 以下。
 *
 * <p>客户端可能拿不到群系的刷怪表，按原版群系类别或标签兜底。
 */
public final class DrownedSpawnRules {
    private DrownedSpawnRules() {
    }

    /** 连续水柱中是否只有脚部这一格有效；头部也有效时交给更高那一格处理。 */
    public static boolean isRiskPosition(
            World level, BlockPos feet, BlockPos head,
            IBlockState floorState, IBlockState feetState, IBlockState headState
    ) {
        // 每个连续且可生成怪物的水柱中，仅保留最高的完全有效位置。
        return isSpawnPosition(level, feet, floorState, feetState)
                && !isSpawnPosition(level, head, feetState, headState);
    }

    /** 单格是否满足本版本的溺尸生成条件，便宜的水与光照判断放在最前。 */
    public static boolean isSpawnPosition(
            World level, BlockPos pos, IBlockState belowState, IBlockState state
    ) {
        // 绝大多数位置都不是水，先用方块状态快速排除，避免无意义地查询光照引擎。
        if (!state.getFluidState().isTagged(FluidTags.WATER)
                || !belowState.getFluidState().isTagged(FluidTags.WATER)
                || level.getFluidState(pos.up()).isTagged(FluidTags.WATER)
                || level.getLightFor(EnumLightType.BLOCK, pos) > 7) {
            return false;
        }

        Biome biome = level.getBiome(pos);
        return biomeAllowsDrowned(biome)
                && (biome.getCategory() == Biome.Category.RIVER
                || pos.getY() < level.getSeaLevel() - 5);
    }

    private static boolean biomeAllowsDrowned(Biome biome) {
        boolean drownedInSpawnList = biome.getSpawns(EnumCreatureType.MONSTER).stream()
                .anyMatch(entry -> entry.entityType == EntityType.DROWNED);
        // 客户端不会可靠同步群系的刷怪表，这里用原版群系类别或标签补足判定。
        return drownedInSpawnList
                || biome.getCategory() == Biome.Category.OCEAN
                || biome.getCategory() == Biome.Category.RIVER;
    }
}
