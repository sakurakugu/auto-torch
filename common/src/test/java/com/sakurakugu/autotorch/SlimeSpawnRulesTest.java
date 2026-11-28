package com.sakurakugu.autotorch;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlimeSpawnRulesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void slimeChunkRuleMatchesVanillaAlgorithm() {
        long seed = 987234911L;
        int hits = 0;
        for (int chunkX = -8; chunkX <= 8; chunkX++) {
            for (int chunkZ = -8; chunkZ <= 8; chunkZ++) {
                boolean chunk = SlimeSpawnRules.isSlimeChunk(chunkX, chunkZ, seed);
                // 坐标重载必须落到同一个区块。
                assertEquals(chunk, SlimeSpawnRules.isSlimeChunk(
                        new BlockPos(chunkX * 16 + 5, 20, chunkZ * 16 + 5), seed));
                if (chunk) {
                    hits++;
                }
            }
        }
        assertTrue(hits > 0 && hits < 17 * 17);
    }

    @Test
    void slabsAndButtonsUseGroundCoveringStates() {
        assertEquals(SlabType.BOTTOM, SlimeSpawnRules.preventionState((BlockItem) Items.STONE_SLAB)
                .getValue(SlabBlock.TYPE));
        assertEquals(AttachFace.FLOOR, SlimeSpawnRules.preventionState((BlockItem) Items.OAK_BUTTON)
                .getValue(FaceAttachedHorizontalDirectionalBlock.FACE));
        assertTrue(SlimeSpawnRules.preventionState((BlockItem) Items.OAK_LEAVES)
                .getValue(BlockStateProperties.PERSISTENT));
    }

    @Test
    void bottomSlabPreventsSpawningWhileTopSlabOnlyRaisesSpawnSurface() {
        assertTrue(SlimeSpawnRules.preventsSpawning(EmptyBlockGetter.INSTANCE, BlockPos.ZERO,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)));
        assertFalse(SlimeSpawnRules.preventsSpawning(EmptyBlockGetter.INSTANCE, BlockPos.ZERO,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)));
    }

    @Test
    void carpetsAreAcceptedButNonBlockAndAirMaterialsAreRejected() {
        assertTrue(SlimeSpawnRules.supportsPrevention(Items.MOSS_CARPET));
        assertFalse(SlimeSpawnRules.supportsPrevention(Items.STICK));
        assertFalse(SlimeSpawnRules.supportsPrevention(Items.AIR));
    }
}
