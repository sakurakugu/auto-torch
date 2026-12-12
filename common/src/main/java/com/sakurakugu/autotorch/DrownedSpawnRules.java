package com.sakurakugu.autotorch;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.biome.Biome;

/**
 * 光照显示与照明任务共用的溺尸生成规则。
 *
 * <p>连续水柱中只有最高的有效位置会真正生成溺尸，因此显示与补光都只认这一格。
 * 本类只做位置判定，补光与标记共用同一份结论，避免两边规则分叉。
 *
 * <p>1.17 及更早版本的敌对生物在方块光 ≤ 7 时即可生成，因此补光要压到 7 以下。
 *
 * <p>同时要求目标格上方不是水，即只处理水柱最顶端那一格。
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
                || level.getFluidState(pos.above()).is(FluidTags.WATER)
                || level.getBrightness(LightLayer.BLOCK, pos) > 7
                || !NaturalSpawner.isSpawnPositionOk(
                        SpawnPlacements.Type.IN_WATER, level, pos, EntityType.DROWNED)) {
            return false;
        }

        Biome biome = level.getBiome(pos);
        boolean drownedInSpawnList = biome.getMobSettings()
                .getMobs(MobCategory.MONSTER).unwrap().stream()
                .anyMatch(entry -> entry.type == EntityType.DROWNED);
        return (drownedInSpawnList
                || biome.getBiomeCategory() == Biome.BiomeCategory.OCEAN
                || biome.getBiomeCategory() == Biome.BiomeCategory.RIVER)
                && (biome.getBiomeCategory() == Biome.BiomeCategory.RIVER
                || pos.getY() < level.getSeaLevel() - 5);
    }
}
