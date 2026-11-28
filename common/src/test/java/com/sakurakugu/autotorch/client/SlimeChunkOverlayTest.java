package com.sakurakugu.autotorch.client;

import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlimeChunkOverlayTest {
    private static final List<Integer> STANDARD_LINE_YS =
            Arrays.asList(-64, -48, -32, -16, 0, 16, 32, 40);

    @Test
    void partialChunkRangeProducesFullChunkBoundaries() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(new BlockPos(8, 20, 8), 1,
                -64, 320, (x, z) -> true);
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS)), bounds);
        assertThrows(UnsupportedOperationException.class, () -> bounds.clear());
        assertThrows(UnsupportedOperationException.class, () -> bounds.get(0).horizontalLineYs().clear());
    }

    @Test
    void negativeCoordinatesAndSharedChunkEdgeAreIncluded() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(new BlockPos(-1, 20, -1), 1,
                -64, 320, (x, z) -> true);
        assertEquals(4, bounds.size());
        assertTrue(bounds.contains(new SlimeChunkOverlay.Boundary(-1, -1, STANDARD_LINE_YS)));
        assertTrue(bounds.contains(new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS)));
    }

    @Test
    void predicateExcludesNonSlimeOrUnloadedChunks() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(new BlockPos(0, 20, 0), 16,
                -64, 320, (x, z) -> x == -1 && z == 1);
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(-1, 1, STANDARD_LINE_YS)), bounds);
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ZERO, 16,
                -64, 320, (x, z) -> false).isEmpty());
    }

    @Test
    void cameraHeightDoesNotMoveBoundariesOrHideUndergroundChunks() {
        List<SlimeChunkOverlay.Boundary> expected = Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, STANDARD_LINE_YS));
        for (int cameraY : new int[]{-80, -64, -1, 20, 39, 40, 100, 320}) {
            assertEquals(expected, SlimeChunkOverlay.boundaries(new BlockPos(8, cameraY, 8), 1,
                    -64, 320, (x, z) -> true));
        }
    }

    @Test
    void sectionLinesUseWorldCoordinatesEvenWithUnalignedWorldBottom() {
        List<SlimeChunkOverlay.Boundary> bounds = SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, -17, 320, (x, z) -> true);
        assertEquals(Arrays.asList(-17, -16, 0, 16, 32, 40), bounds.get(0).horizontalLineYs());
        assertEquals(-17, bounds.get(0).minY());
        assertEquals(40, bounds.get(0).maxY());
    }

    @Test
    void clipsToWorldTopAndAvoidsDuplicateSectionLines() {
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, Arrays.asList(0, 16, 30))),
                SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, 0, 30, (x, z) -> true));
        assertEquals(Arrays.asList(new SlimeChunkOverlay.Boundary(0, 0, Arrays.asList(16, 32))),
                SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, 16, 32, (x, z) -> true));
    }

    @Test
    void skipsWorldsWithoutAnyUndergroundSpawnHeight() {
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, 40, 320, (x, z) -> true).isEmpty());
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, 48, 320, (x, z) -> true).isEmpty());
        assertTrue(SlimeChunkOverlay.boundaries(BlockPos.ZERO, 0, -64, -64, (x, z) -> true).isEmpty());
    }
}
