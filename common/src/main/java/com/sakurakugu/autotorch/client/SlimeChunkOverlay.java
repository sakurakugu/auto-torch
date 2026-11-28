package com.sakurakugu.autotorch.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiPredicate;

import net.minecraft.util.math.BlockPos;

/** 区块边框只反映范围，不受地形、照明或已铺材料影响。 */
final class SlimeChunkOverlay {
    private SlimeChunkOverlay() {
    }

    static List<Boundary> boundaries(BlockPos center, int horizontalRange,
            int worldMinY, int worldMaxY, BiPredicate<Integer, Integer> includeChunk) {
        int maxY = Math.min(40, worldMaxY);
        if (worldMinY >= maxY) {
            return Collections.emptyList();
        }
        // 高度固定在世界坐标上，子区块分隔线不会随相机升降而移动。
        List<Integer> lineYs = new ArrayList<Integer>();
        lineYs.add(Integer.valueOf(worldMinY));
        for (int y = (Math.floorDiv(worldMinY, 16) + 1) * 16; y < maxY; y += 16) {
            lineYs.add(Integer.valueOf(y));
        }
        lineYs.add(Integer.valueOf(maxY));
        List<Integer> horizontalLineYs = Collections.unmodifiableList(lineYs);
        List<Boundary> result = new ArrayList<Boundary>();
        for (int x = Math.floorDiv(center.getX() - horizontalRange, 16);
                x <= Math.floorDiv(center.getX() + horizontalRange, 16); x++) {
            for (int z = Math.floorDiv(center.getZ() - horizontalRange, 16);
                    z <= Math.floorDiv(center.getZ() + horizontalRange, 16); z++) {
                if (includeChunk.test(Integer.valueOf(x), Integer.valueOf(z))) {
                    result.add(new Boundary(x, z, horizontalLineYs));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** 横线包含固定的上下沿及内部子区块边界，上沿不属于可生成高度。 */
    static final class Boundary {
        private final int chunkX;
        private final int chunkZ;
        private final List<Integer> horizontalLineYs;

        Boundary(int chunkX, int chunkZ, List<Integer> horizontalLineYs) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.horizontalLineYs = horizontalLineYs;
        }

        int chunkX() {
            return chunkX;
        }

        int chunkZ() {
            return chunkZ;
        }

        List<Integer> horizontalLineYs() {
            return horizontalLineYs;
        }

        int minY() {
            return horizontalLineYs.get(0).intValue();
        }

        int maxY() {
            return horizontalLineYs.get(horizontalLineYs.size() - 1).intValue();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof Boundary)) {
                return false;
            }
            Boundary boundary = (Boundary) other;
            return chunkX == boundary.chunkX && chunkZ == boundary.chunkZ
                    && horizontalLineYs.equals(boundary.horizontalLineYs);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(Integer.valueOf(chunkX), Integer.valueOf(chunkZ), horizontalLineYs);
        }
    }
}
