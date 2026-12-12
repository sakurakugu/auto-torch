package com.sakurakugu.autotorch;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/**
 * 光照显示与照明任务共用的溺尸生成规则。
 *
 * <p>连续水柱中只有最高的有效位置会真正生成溺尸，因此显示与补光都只认这一格。
 * 本类只做位置判定，补光与标记共用同一份结论，避免两边规则分叉。
 *
 * <p>1.18 起敌对生物只在方块光 0 生成，补光到 1 就能阻止刷怪。
 *
 * <p>客户端可能拿不到群系的刷怪表，按原版群系类别或标签兜底。
 */
public final class DrownedSpawnRules {
    private DrownedSpawnRules() {
    }

    /** 连续水柱中是否只有脚部这一格有效；头部也有效时交给更高那一格处理。 */
    public static boolean isRiskPosition(
            Level level, BlockPos feet, BlockPos head,
            BlockState floorState, BlockState feetState, BlockState headState
    ) {
        // 每个连续且可生成怪物的水柱中，仅保留最高的完全有效位置。
        return isSpawnPosition(level, feet, floorState, feetState)
                && !isSpawnPosition(level, head, feetState, headState);
    }

    /** 单格是否满足本版本的溺尸生成条件，便宜的水与光照判断放在最前。 */
    public static boolean isSpawnPosition(
            Level level, BlockPos pos, BlockState belowState, BlockState state
    ) {
        // 绝大多数位置都不是水，先用方块状态快速排除，避免无意义地查询光照引擎。
        if (!state.getFluidState().is(FluidTags.WATER)
                || !belowState.getFluidState().is(FluidTags.WATER)
                || level.getBrightness(LightLayer.BLOCK, pos) != 0) {
            return false;
        }

        // 1.21.11 中该放置规则在客户端扫描时不能可靠地判定水柱，水体条件已在上方完整检查。
        Holder<Biome> biome = level.getBiome(pos);
        return biomeAllowsDrowned(biome)
                && (biome.is(BiomeTags.MORE_FREQUENT_DROWNED_SPAWNS)
                || pos.getY() < level.getSeaLevel() - 5);
    }

    private static boolean biomeAllowsDrowned(Holder<Biome> biome) {
        boolean drownedInSpawnList = biome.value().getMobSettings()
                .getMobs(MobCategory.MONSTER).unwrap().stream()
                .anyMatch(entry -> entry.value().type() == EntityType.DROWNED);
        // 客户端不会可靠同步群系的刷怪表，这里用原版群系类别或标签补足判定。
        return drownedInSpawnList
                || biome.is(BiomeTags.IS_OCEAN)
                || biome.is(BiomeTags.MORE_FREQUENT_DROWNED_SPAWNS)
                || biome.is(Biomes.DRIPSTONE_CAVES);
    }
}
