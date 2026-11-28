package com.sakurakugu.autotorch.server;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.util.math.BlockPos;

/** 只扩展与选区实际相交的区块水平边界，保留选区高度并限制脚部 Y 小于 40。 */
final class SlimePreventionArea {
    private final List<int[]> chunks = new ArrayList<int[]>();
    private final int minY;
    private final int height;

    SlimePreventionArea(AreaZone selection, int scanMinY, int scanMaxY,
            BiPredicate<Integer, Integer> isSlimeChunk) {
        minY = scanMinY;
        height = Math.max(0, Math.min(39, scanMaxY) - minY + 1);
        if (height == 0) {
            return;
        }
        BlockPos min = selection.min();
        BlockPos max = selection.max();
        for (int x = Math.floorDiv(min.getX(), 16); x <= Math.floorDiv(max.getX(), 16); x++) {
            for (int z = Math.floorDiv(min.getZ(), 16); z <= Math.floorDiv(max.getZ(), 16); z++) {
                AreaZone column = new AreaZone(AreaShape.BOX,
                        new BlockPos(x * 16, min.getY(), z * 16),
                        new BlockPos(x * 16 + 15, max.getY(), z * 16 + 15));
                if (selection.intersects(column) && isSlimeChunk.test(Integer.valueOf(x), Integer.valueOf(z))) {
                    chunks.add(new int[]{x, z});
                }
            }
        }
    }

    long volume() {
        return (long) chunks.size() * 256L * height;
    }

    BlockPos positionAt(long index) {
        if (index < 0 || index >= volume()) {
            throw new IndexOutOfBoundsException();
        }
        long perChunk = (long) height * 256L;
        int[] chunk = chunks.get((int) (index / perChunk));
        int local = (int) (index % perChunk);
        return new BlockPos(chunk[0] * 16 + local % 16, minY + local / 256,
                chunk[1] * 16 + local / 16 % 16);
    }
}
