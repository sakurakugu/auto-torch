package com.sakurakugu.autotorch;

import net.minecraft.world.World;
import net.minecraft.util.math.BlockPos;
import net.minecraft.block.state.IBlockState;

/**
 * 光照显示与照明任务共用的溺尸生成规则。
 *
 * <p>连续水柱中只有最高的有效位置会真正生成溺尸，因此显示与补光都只认这一格。
 * 本类只做位置判定，补光与标记共用同一份结论，避免两边规则分叉。
 *
 * <p>该版本没有溺尸实体，判定恒为 false。
 */
public final class DrownedSpawnRules {
    private DrownedSpawnRules() {
    }

    /** 该版本没有溺尸实体，判定恒为 false；保留统一入口，各版本调用点不必分叉。 */
    public static boolean isRiskPosition(World level, BlockPos feet, BlockPos head,
            IBlockState floorState, IBlockState feetState, IBlockState headState) {
        return false;
    }

}
