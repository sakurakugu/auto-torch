package com.sakurakugu.autotorch;

import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本版本无法在单元测试中引导原版注册表，因此只验证不依赖方块的史莱姆区块算法。
 * 期望值按原版 WorldgenRandom.seedSlimeChunk 的 int 溢出与 floorDiv 语义预先计算。
 */
class SlimeSpawnRulesTest {
    @Test
    void matchesVanillaChunkSeedForPositiveAndNegativeCoordinates() {
        assertFalse(SlimeSpawnRules.isSlimeChunk(0, 0, 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(3, 7, 0L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(0, 10, 0L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(0, 13, 0L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(-2, 0, 0L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(1, -3, 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(0, 0, 12345L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(-3, 7, 12345L));
    }

    @Test
    void blockPosOverloadUsesFloorDivisionOnBothAxes() {
        // 方块坐标 -17 落在区块 -2，-33 落在区块 -3；直接截断除法会得到错误结果。
        assertTrue(SlimeSpawnRules.isSlimeChunk(new BlockPos(-17, 20, 0), 0L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(new BlockPos(16, 20, -33), 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(new BlockPos(0, 20, 0), 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(new BlockPos(15, 20, 15), 0L));
    }
}
