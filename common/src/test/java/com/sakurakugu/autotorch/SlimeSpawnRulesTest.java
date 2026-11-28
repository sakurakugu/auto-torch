package com.sakurakugu.autotorch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 1.16.5 适配版：单元格数据包标签无法在单元测试里重载，只验证纯逻辑与材质判定。 */
class SlimeSpawnRulesTest {
    @BeforeAll
    static void bootstrap() {
        // 1.16.5 没有 SharedConstants#tryDetectVersion，Bootstrap 会自行检测版本。
        Bootstrap.bootStrap();
        // 单元测试没有数据包；显式把静态标签绑定为空，避免防生成标签未绑定时报错。
        net.minecraft.tags.StaticTags.resetAllToEmpty();
    }

    @Test
    void slimeChunkCheckFollowsVanillaAlgorithm() {
        // 与 WorldgenRandom.seedSlimeChunk 的调用方式一致：同一区块内任意位置结论相同。
        long seed = 123456789L;
        for (int chunkX = -2; chunkX <= 2; chunkX++) {
            for (int chunkZ = -2; chunkZ <= 2; chunkZ++) {
                boolean expected = SlimeSpawnRules.isSlimeChunk(chunkX, chunkZ, seed);
                assertEquals(expected, SlimeSpawnRules.isSlimeChunk(
                        new BlockPos(chunkX * 16 + 7, 20, chunkZ * 16 + 9), seed));
            }
        }
    }

    @Test
    void acceptsByBehaviorIncludingBlocksOutsideOriginalMaterialFamilies() {
        for (Item item : new Item[]{Items.RED_CARPET, Items.STONE_SLAB,
                Items.OAK_BUTTON, Items.STONE_PRESSURE_PLATE, Items.LIGHT_WEIGHTED_PRESSURE_PLATE,
                Items.GLASS, Items.IRON_BARS, Items.LANTERN, Items.STONE_STAIRS, Items.OAK_LEAVES}) {
            assertTrue(SlimeSpawnRules.supportsPrevention(item), item.toString());
        }
        for (Item item : new Item[]{Items.TORCH, Items.STONE, Items.DIRT, Items.STICK}) {
            assertFalse(SlimeSpawnRules.supportsPrevention(item), item.toString());
        }
    }

    @Test
    void slabsAndButtonsUseGroundCoveringStates() {
        assertEquals(SlabType.BOTTOM, SlimeSpawnRules.preventionState((BlockItem) Items.STONE_SLAB)
                .getValue(SlabBlock.TYPE));
        assertEquals(AttachFace.FLOOR, SlimeSpawnRules.preventionState((BlockItem) Items.OAK_BUTTON)
                .getValue(FaceAttachedHorizontalDirectionalBlock.FACE));
        assertFalse(SlimeSpawnRules.preventsSpawning(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                BlockPos.ZERO, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)));
        assertTrue(SlimeSpawnRules.preventsSpawning(net.minecraft.world.level.EmptyBlockGetter.INSTANCE,
                BlockPos.ZERO, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)));
        assertTrue(SlimeSpawnRules.preventionState((BlockItem) Items.OAK_LEAVES)
                .getValue(BlockStateProperties.PERSISTENT));
    }

    @Test
    void sharedSpawnCheckRejectsNearbyWallsAndLowCeilings() {
        assertTrue(SlimeSpawnRules.isSpawnPositionOk(level(new HashMap<>()), BlockPos.ZERO));
        for (BlockPos obstruction : List.of(new BlockPos(1, 0, 0), new BlockPos(-1, 0, 0),
                new BlockPos(0, 0, 1), new BlockPos(0, 0, -1), new BlockPos(0, 2, 0))) {
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            blocks.put(obstruction, Blocks.STONE.defaultBlockState());
            assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(blocks), BlockPos.ZERO), obstruction.toString());
        }
        // 碰撞箱跨区块读取邻接方块，不能在边缘只检查脚部所在区块。
        Map<BlockPos, BlockState> edge = new HashMap<>();
        edge.put(new BlockPos(16, 0, 15), Blocks.STONE.defaultBlockState());
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(edge), new BlockPos(15, 0, 15)));
    }

    @Test
    void sharedSpawnCheckHonorsGroundAndExistingPreventionCollision() {
        Map<BlockPos, BlockState> glassFloor = new HashMap<>();
        glassFloor.put(BlockPos.ZERO.below(), Blocks.GLASS.defaultBlockState());
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(glassFloor), BlockPos.ZERO));
        Map<BlockPos, BlockState> carpet = new HashMap<>();
        carpet.put(BlockPos.ZERO, Blocks.RED_CARPET.defaultBlockState());
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(carpet), BlockPos.ZERO));
    }

    private static LevelReader level(Map<BlockPos, BlockState> blocks) {
        return new FakeLevel(blocks);
    }

    /** 只实现生成检查会用到的方法，其余世界查询直接失败，确保判定不依赖实体或区块加载。 */
    private static final class FakeLevel implements LevelReader {
        private final Map<BlockPos, BlockState> blocks;
        private final WorldBorder worldBorder = new WorldBorder();

        private FakeLevel(Map<BlockPos, BlockState> blocks) {
            this.blocks = blocks;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState state = blocks.get(pos);
            if (state != null) {
                return state;
            }
            return (pos.getY() < 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public WorldBorder getWorldBorder() {
            return worldBorder;
        }

        @Override
        public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
            return this;
        }

        @Override
        public Stream<VoxelShape> getEntityCollisions(Entity entity, AABB box, Predicate<Entity> predicate) {
            return Stream.empty();
        }

        @Override
        public ChunkAccess getChunk(int chunkX, int chunkZ, ChunkStatus status, boolean requireChunk) {
            throw new UnsupportedOperationException("不应查询区块");
        }

        @Override
        public boolean hasChunk(int chunkX, int chunkZ) {
            throw new UnsupportedOperationException("不应查询区块");
        }

        @Override
        public int getHeight(Heightmap.Types type, int x, int z) {
            throw new UnsupportedOperationException("不应查询高度图");
        }

        @Override
        public int getSkyDarken() {
            throw new UnsupportedOperationException("不应查询天空亮度");
        }

        @Override
        public BiomeManager getBiomeManager() {
            throw new UnsupportedOperationException("不应查询生物群系");
        }

        @Override
        public Biome getUncachedNoiseBiome(int x, int y, int z) {
            throw new UnsupportedOperationException("不应查询生物群系");
        }

        @Override
        public float getShade(net.minecraft.core.Direction direction, boolean shade) {
            throw new UnsupportedOperationException("不应查询明暗");
        }

        @Override
        public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() {
            throw new UnsupportedOperationException("不应查询光照引擎");
        }

        @Override
        public boolean isClientSide() {
            throw new UnsupportedOperationException("不应查询侧别");
        }

        @Override
        public int getSeaLevel() {
            throw new UnsupportedOperationException("不应查询海平面");
        }

        @Override
        public DimensionType dimensionType() {
            throw new UnsupportedOperationException("不应查询维度类型");
        }

        @Override
        public String toString() {
            return "FakeLevel";
        }
    }
}
