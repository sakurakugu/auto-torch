package com.sakurakugu.autotorch;

import java.util.Random;

import net.minecraft.block.BlockSlab;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 史莱姆区块种子公式、方块坐标换算，以及默认防生成材料的筛选结果。
 * 1.10.2 的原版方块/物品注册表需要显式 Bootstrap 才能访问。
 */
class SlimeSpawnRulesTest {
    @BeforeAll
    static void bootstrapRegistries() {
        try {
            Bootstrap.register();
        } catch (Throwable ignored) {
            // Forge 开发环境的部分初始化需要 LaunchClassLoader；方块/物品注册表在此之前已完成注册。
        }
    }

    @Test
    void slimeChunkUsesVanillaSeedFormula() {
        int[] chunkXs = new int[]{0, 1, -1, 123, -456};
        int[] chunkZs = new int[]{0, 7, -7, 321, -654};
        long[] seeds = new long[]{0L, 1L, -123456789L, 987234911L};
        for (int chunkX : chunkXs) {
            for (int chunkZ : chunkZs) {
                for (long seed : seeds) {
                    // 与原版 WorldgenRandom.seedSlimeChunk 相同的公式（int 乘法按原版溢出规则）。
                    long value = seed + (long) (chunkX * chunkX * 4987142) + (long) (chunkX * 5947611)
                            + (long) (chunkZ * chunkZ) * 4392871L + (long) (chunkZ * 389711) ^ 987234911L;
                    boolean expected = new Random(value).nextInt(10) == 0;
                    assertEquals(expected, SlimeSpawnRules.isSlimeChunk(chunkX, chunkZ, seed),
                            chunkX + "," + chunkZ + "," + seed);
                }
            }
        }
    }

    @Test
    void blockPositionsUseFlooredChunkCoordinates() {
        for (int x : new int[]{-33, -17, -16, -1, 0, 15, 16, 31, 32}) {
            for (int z : new int[]{-33, -1, 0, 15, 16, 31}) {
                assertEquals(SlimeSpawnRules.isSlimeChunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16), 42L),
                        SlimeSpawnRules.isSlimeChunk(new BlockPos(x, 20, z), 42L), x + "," + z);
            }
        }
    }

    /** 默认防生成材料是下半台阶：有碰撞、不会抬高生成面，且放置状态必须是下半。 */
    @Test
    void defaultPreventionMaterialIsBottomSlab() {
        Item slab = Item.REGISTRY.getObject(new ResourceLocation("minecraft:stone_slab"));
        assertTrue(slab instanceof ItemBlock, "stone_slab 必须是方块物品");
        assertTrue(SlimeSpawnRules.supportsPrevention(slab), "stone_slab 必须是有效的防生成材料");
        IBlockState state = SlimeSpawnRules.preventionState((ItemBlock) slab);
        assertEquals(BlockSlab.EnumBlockHalf.BOTTOM, state.getValue(BlockSlab.HALF));
    }
}
