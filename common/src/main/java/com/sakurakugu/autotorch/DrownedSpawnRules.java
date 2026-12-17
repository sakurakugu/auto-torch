package com.sakurakugu.autotorch;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 光照显示与照明任务共用的溺尸生成规则。
 *
 * <p>判定完全对齐原版：一格水要能刷出溺尸，需要上下都是水，且满足
 * {@link SpawnPlacementTypes#IN_WATER}、方块光为 0、当前位置的刷怪表包含溺尸，
 * 并且位于频发溺尸的群系或海平面以下 5 格。连续水柱中只有最高的有效位置会真正生成，
 * 因此显示与补光都只认这一格，避免同一水柱被重复处理。</p>
 */
public final class DrownedSpawnRules {
    private DrownedSpawnRules() {
    }

    /** 连续水柱中是否只有脚部这一格有效；头部也有效时说明还有更高的位置，交给上面那一格处理。 */
    public static boolean isRiskPosition(
            LevelReader level, BlockPos feet, BlockPos head,
            BlockState floorState, BlockState feetState, BlockState headState
    ) {
        return isSpawnPosition(level, feet, floorState, feetState)
                && !isSpawnPosition(level, head, feetState, headState);
    }

    /** 单格是否满足原版溺尸生成条件。便宜的判断在前，避免无谓地查询光照与群系。 */
    public static boolean isSpawnPosition(
            LevelReader level, BlockPos pos, BlockState belowState, BlockState state
    ) {
        return isWaterColumn(belowState, state)
                && isDarkEnoughToSpawn(level, pos)
                && isSpawnPlacementValid(level, pos)
                && hasDrownedInSpawnList(level, pos)
                && isDeepEnoughOrMoreFrequent(level, pos);
    }

    /** 原版要求目标格与其下方都是水；只需方块状态，便于脱离世界单独校验。 */
    public static boolean isWaterColumn(BlockState belowState, BlockState state) {
        return state.getFluidState().is(FluidTags.WATER)
                && belowState.getFluidState().is(FluidTags.WATER);
    }

    /** 原版怪物生成要求方块光为 0，光照显示与补光都以这一等级为准。 */
    public static boolean isDarkEnoughToSpawn(LevelReader level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) == 0;
    }

    /** 水中的放置类型检查，包含方块碰撞与流体条件。 */
    public static boolean isSpawnPlacementValid(LevelReader level, BlockPos pos) {
        return SpawnPlacementTypes.IN_WATER.isSpawnPositionOk(level, pos, EntityTypes.DROWNED);
    }

    /** 当前位置的刷怪表是否包含溺尸，群系、月相与世界类型都由原版属性统一决定。 */
    public static boolean hasDrownedInSpawnList(LevelReader level, BlockPos pos) {
        // 26.3 起 getMobsInCategory 可以返回 null（该群系未配置这一刷怪类别）；
        // 缺类别应当视为该群系没有溺尸候选，而不是让光照显示直接空指针崩溃。
        var monsterSpawns = level.environmentAttributes()
                .getValue(EnvironmentAttributes.NATURAL_MOB_SPAWNS, pos)
                .getMobsInCategory(MobCategory.MONSTER);
        return monsterSpawns != null && monsterSpawns.unwrap().stream()
                .anyMatch(entry -> entry.value().type() == EntityTypes.DROWNED);
    }

    /** 原版只让溺尸在海平面以下 5 格或频发溺尸的群系生成。 */
    public static boolean isDeepEnoughOrMoreFrequent(LevelReader level, BlockPos pos) {
        return level.getBiome(pos).is(BiomeTags.MORE_FREQUENT_DROWNED_SPAWNS)
                || pos.getY() < level.getSeaLevel() - 5;
    }
}
