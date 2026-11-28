package com.sakurakugu.autotorch.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import net.minecraft.core.BlockPos;

/** 区块边框只反映范围，不受地形、照明或已铺材料影响。 */
final class SlimeChunkOverlay {
    private SlimeChunkOverlay() {
    }

    static List<Boundary> boundaries(BlockPos center, int horizontalRange,
            int worldMinY, int worldMaxY, BiPredicate<Integer, Integer> includeChunk) {
        int maxY = Math.min(40, worldMaxY);
        if (worldMinY >= maxY) {
            return List.of();
        }
        // 高度固定在世界坐标上，子区块分隔线不会随相机升降而移动。
        List<Integer> lineYs = new ArrayList<>();
        lineYs.add(worldMinY);
        for (int y = (Math.floorDiv(worldMinY, 16) + 1) * 16; y < maxY; y += 16) {
            lineYs.add(y);
        }
        lineYs.add(maxY);
        List<Integer> horizontalLineYs = List.copyOf(lineYs);
        List<Boundary> result = new ArrayList<>();
        for (int x = Math.floorDiv(center.getX() - horizontalRange, 16);
                x <= Math.floorDiv(center.getX() + horizontalRange, 16); x++) {
            for (int z = Math.floorDiv(center.getZ() - horizontalRange, 16);
                    z <= Math.floorDiv(center.getZ() + horizontalRange, 16); z++) {
                if (includeChunk.test(x, z)) {
                    result.add(new Boundary(x, z, horizontalLineYs));
                }
            }
        }
        return List.copyOf(result);
    }

    /** 横线包含固定的上下沿及内部子区块边界，上沿不属于可生成高度。 */
    record Boundary(int chunkX, int chunkZ, List<Integer> horizontalLineYs) {
        Boundary {
            horizontalLineYs = List.copyOf(horizontalLineYs);
        }

        int minY() {
            return horizontalLineYs.get(0);
        }

        int maxY() {
            return horizontalLineYs.get(horizontalLineYs.size() - 1);
        }
    }
}
