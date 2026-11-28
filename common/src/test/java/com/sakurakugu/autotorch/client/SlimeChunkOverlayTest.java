package com.sakurakugu.autotorch.client;

import java.util.Arrays;
import java.util.List;
import com.sakurakugu.autotorch.compat.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlimeChunkOverlayTest {
    // 1.7.10 世界高度为 0~256，地下生成高度上限固定为 Y=40。
    private static final List<Integer> STANDARD_LINE_YS = Arrays.asList(0, 16, 32, 40);

    @Test
    void partialChunkRangeProducesFullChunkBoundaries() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(
                new BlockPos(8, 20, 8), 1, 0, 256, (x, z) -> true);
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS)), bounds);
        assertThrows(UnsupportedOperationException.class, () -> bounds.clear());
        assertThrows(UnsupportedOperationException.class, () -> bounds.get(0).horizontalLineYs().clear());
    }

    @Test
    void negativeCoordinatesAndSharedChunkEdgeAreIncluded() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(
                new BlockPos(-1, 20, -1), 1, 0, 256, (x, z) -> true);
        assertEquals(4, bounds.size());
        assertTrue(bounds.contains(new SlimeChunkOverlay.Boundary(-1, -1, STANDARD_LINE_YS)));
        assertTrue(bounds.contains(new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS)));
    }

    @Test
    void predicateExcludesNonSlimeOrUnloadedChunks() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(
                new BlockPos(0, 20, 0), 16, 0, 256, (x, z) -> x == -1 && z == 1);
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(-1, 1, STANDARD_LINE_YS)), bounds);
        assertTrue(SlimeChunkOverlay.boundaries(
                BlockPos.ORIGIN, 16, 0, 256, (x, z) -> false).isEmpty());
    }

    @Test
    void cameraHeightDoesNotMoveBoundariesOrHideUndergroundChunks() {
        List<SlimeChunkOverlay.Boundary> expected = Arrays.asList(
                new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS));
        for (int cameraY : new int[]{0, 20, 39, 40, 100, 256}) {
            assertEquals(expected, SlimeChunkOverlay.boundaries(
                    new BlockPos(8, cameraY, 8), 1, 0, 256, (x, z) -> true));
        }
    }

    @Test
    void sectionLinesUseWorldCoordinatesEvenWithUnalignedWorldBottom() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(
                BlockPos.ORIGIN, 0, 7, 256, (x, z) -> true);
        assertEquals(Arrays.asList(7, 16, 32, 40), bounds.get(0).horizontalLineYs());
        assertEquals(7, bounds.get(0).minY());
        assertEquals(40, bounds.get(0).maxY());
    }

    @Test
    void clipsToWorldTopAndAvoidsDuplicateSectionLines() {
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, Arrays.asList(0, 16, 30))),
                SlimeChunkOverlay.boundaries(BlockPos.ORIGIN, 0, 0, 30, (x, z) -> true));
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, Arrays.asList(16, 32))),
                SlimeChunkOverlay.boundaries(BlockPos.ORIGIN, 0, 16, 32, (x, z) -> true));
    }

    @Test
    void skipsWorldsWithoutAnyUndergroundSpawnHeight() {
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ORIGIN, 0, 40, 256, (x, z) -> true).isEmpty());
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ORIGIN, 0, 48, 256, (x, z) -> true).isEmpty());
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ORIGIN, 0, 0, 0, (x, z) -> true).isEmpty());
    }
}
