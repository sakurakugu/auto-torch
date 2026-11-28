package com.sakurakugu.autotorch.server;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import com.sakurakugu.autotorch.compat.BlockPos;
import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;

/** 只扩展与选区实际相交的区块水平边界，保留选区高度并限制脚部 Y 小于 40。 */
final class SlimePreventionArea {
    private final List<ChunkColumn> chunks = new ArrayList<>();
    private final int minY;
    private final int height;

    SlimePreventionArea(AreaZone selection, int scanMinY, int scanMaxY,
            BiPredicate<Integer, Integer> isSlimeChunk) {
        minY = scanMinY;
        // 1.7.10 世界高度为 0~256，脚部 Y 必须小于 40 才是地下史莱姆区块。
        height = Math.max(0, Math.min(39, scanMaxY) - minY + 1);
        if (height == 0) return;
        BlockPos min = selection.min();
        BlockPos max = selection.max();
        for (int x = Math.floorDiv(min.getX(), 16); x <= Math.floorDiv(max.getX(), 16); x++) {
            for (int z = Math.floorDiv(min.getZ(), 16); z <= Math.floorDiv(max.getZ(), 16); z++) {
                AreaZone column = new AreaZone(AreaShape.BOX,
                        new BlockPos(x * 16, min.getY(), z * 16),
                        new BlockPos(x * 16 + 15, max.getY(), z * 16 + 15));
                if (selection.intersects(column) && isSlimeChunk.test(x, z)) {
                    chunks.add(new ChunkColumn(x, z));
                }
            }
        }
    }

    long volume() { return (long) chunks.size() * 256 * height; }

    BlockPos positionAt(long index) {
        if (index < 0 || index >= volume()) throw new IndexOutOfBoundsException();
        long perChunk = (long) height * 256;
        ChunkColumn chunk = chunks.get((int) (index / perChunk));
        int local = (int) (index % perChunk);
        return new BlockPos(chunk.x * 16 + local % 16, minY + local / 256,
                chunk.z * 16 + local / 16 % 16);
    }

    private static final class ChunkColumn {
        private final int x;
        private final int z;

        private ChunkColumn(int x, int z) {
            this.x = x;
            this.z = z;
        }
    }
}
