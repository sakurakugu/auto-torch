package com.sakurakugu.autotorch;

import com.sakurakugu.autotorch.compat.BlockPos;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCarpet;
import net.minecraft.block.BlockRail;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockStoneSlab;
import net.minecraft.block.BlockTorch;
import net.minecraft.block.material.Material;
import net.minecraft.item.ItemBlock;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.7.10 的区块判定只测纯逻辑；原版方块/物品注册表由 FML 在加载阶段填充，
 * 单元测试里直接构造方块实例验证材料判定，isSpawnPositionOk 由游戏内验证。
 */
class SlimeSpawnRulesTest {
    @Test
    void matchesKnownSlimeChunksForFixedSeed() {
        // 期望值由 vanilla 种子公式独立计算：seed ^ 987234911 等组合。
        assertTrue(SlimeSpawnRules.isSlimeChunk(0, 0, 987234911L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(-2, 3, 987234911L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(0, 0, 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(1, 0, 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(0, 1, 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(-1, -1, 0L));
    }

    @Test
    void derivesChunkFromBlockPositionAcrossNegativeCoordinates() {
        assertTrue(SlimeSpawnRules.isSlimeChunk(new BlockPos(0, 40, 0), 987234911L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(new BlockPos(15, 0, 15), 987234911L));
        assertTrue(SlimeSpawnRules.isSlimeChunk(new BlockPos(-32, 20, 48), 987234911L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(new BlockPos(16, 0, 0), 0L));
        assertFalse(SlimeSpawnRules.isSlimeChunk(new BlockPos(0, 0, 16), 0L));
    }

    @Test
    void acceptsBottomSlabAsPreventionMaterial() {
        // 默认材料为 stone_slab，默认元数据 0 即下半砖：有碰撞且不把生成面抬到上一格。
        assertEquals("minecraft:stone_slab",
                ConfigDefinitions.TASK_DEFAULT_SLIME_PREVENTION_ITEM.defaultValue());
        BlockSlab slab = new BlockStoneSlab(false);
        assertTrue(SlimeSpawnRules.supportsPrevention(new ItemBlock(slab)));
        assertTrue(SlimeSpawnRules.preventsSpawning(slab));
        assertEquals(0, SlimeSpawnRules.preventionMetadata());
        // 整格实心方块会在上方形成新的生成面；铁轨与火把在 1.7.10 没有碰撞。
        // 这些方块的构造器是 protected，用匿名子类实例化以避免依赖 FML 注册表。
        assertFalse(SlimeSpawnRules.preventsSpawning(new Block(Material.rock) { }));
        assertFalse(SlimeSpawnRules.preventsSpawning(new BlockRail() { }));
        assertFalse(SlimeSpawnRules.preventsSpawning(new BlockTorch() { }));
        // 地毯使用 MaterialLogic，但默认下半形态有碰撞，仍属于有效材料。
        assertTrue(SlimeSpawnRules.preventsSpawning(new BlockCarpet() { }));
    }
}
