package com.sakurakugu.autotorch.server;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlimePreventionAreaTest {
    @Test
    void partialChunkExpandsHorizontallyButPreservesHeight() {
        AreaZone selection = box(3, 12, 5, 6, 14, 9);
        SlimePreventionArea area = new SlimePreventionArea(selection, 12, 14, (x, z) -> true);
        Set<BlockPos> positions = positions(area);

        assertEquals(3 * 256, positions.size());
        assertTrue(positions.contains(new BlockPos(0, 12, 0)));
        assertTrue(positions.contains(new BlockPos(15, 14, 15)));
        for (BlockPos pos : positions) {
            assertTrue(pos.getY() >= 12 && pos.getY() <= 14);
        }
        assertThrows(IndexOutOfBoundsException.class, () -> area.positionAt(area.volume()));
    }

    @Test
    void negativeBoundaryAndSlimeChunkFilterAreRespected() {
        SlimePreventionArea area = new SlimePreventionArea(box(-1, 20, 0, 0, 20, 0), 20, 20,
                (x, z) -> x.intValue() < 0);
        assertEquals(256L, area.volume());
        assertEquals(new BlockPos(-16, 20, 0), area.positionAt(0));
        assertEquals(new BlockPos(-1, 20, 15), area.positionAt(255));
    }

    @Test
    void generationHeightStopsBeforeForty() {
        assertEquals(256L, new SlimePreventionArea(box(0, 39, 0, 0, 45, 0), 39, 45, (x, z) -> true).volume());
        assertEquals(0L, new SlimePreventionArea(box(0, 40, 0, 0, 45, 0), 40, 45, (x, z) -> true).volume());
    }

    @Test
    void sphereBoundingBoxCornersDoNotExpandIntoUnrelatedChunks() {
        AreaZone sphere = new AreaZone(AreaShape.SPHERE, new BlockPos(8, 20, 8), new BlockPos(18, 20, 8));
        SlimePreventionArea area = new SlimePreventionArea(sphere, 10, 30, (x, z) -> true);
        Set<BlockPos> positions = positions(area);
        assertEquals(5L * 256 * 21, area.volume());
        assertTrue(positions.contains(new BlockPos(-16, 10, 0)));
        assertFalse(positions.contains(new BlockPos(-1, 20, -1)));
        assertFalse(positions.contains(new BlockPos(16, 20, 16)));
    }

    @Test
    void exclusionOutsideOriginalSelectionStillCoversExpandedPositions() {
        SlimePreventionArea area = new SlimePreventionArea(box(5, 20, 5, 5, 20, 5), 20, 20, (x, z) -> true);
        AreaZoneIndex exclusions = new AreaZoneIndex(Arrays.asList(box(10, 20, 0, 15, 20, 15)));
        int remaining = 0;
        for (BlockPos pos : positions(area)) {
            if (!exclusions.contains(pos)) {
                remaining++;
            }
        }
        assertEquals(160, remaining);
    }

    private static Set<BlockPos> positions(SlimePreventionArea area) {
        Set<BlockPos> positions = new HashSet<BlockPos>();
        for (long i = 0; i < area.volume(); i++) {
            assertTrue(positions.add(area.positionAt(i)));
        }
        return positions;
    }

    private static AreaZone box(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new AreaZone(AreaShape.BOX, new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2));
    }
}
