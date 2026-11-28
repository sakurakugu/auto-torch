package com.sakurakugu.autotorch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlimeSpawnRulesTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void acceptsByBehaviorIncludingBlocksOutsideOriginalMaterialFamilies() {
        for (Item item : new Item[]{Items.RED_CARPET, Items.MOSS_CARPET, Items.STONE_SLAB,
                Items.OAK_BUTTON, Items.STONE_PRESSURE_PLATE, Items.LIGHT_WEIGHTED_PRESSURE_PLATE,
                Items.GLASS, Items.IRON_BARS, Items.LANTERN, Items.STONE_STAIRS, Items.OAK_LEAVES}) {
            assertTrue(SlimeSpawnRules.supportsPrevention(item), item.toString());
        }
        for (Item item : new Item[]{Items.TORCH, Items.STONE, Items.DIRT, Items.STICK, Items.GRASS}) {
            assertFalse(SlimeSpawnRules.supportsPrevention(item), item.toString());
        }
    }

    @Test
    void slabsAndButtonsUseGroundCoveringStates() {
        assertEquals(SlabType.BOTTOM, SlimeSpawnRules.preventionState((BlockItem) Items.STONE_SLAB).getValue(SlabBlock.TYPE));
        assertEquals(AttachFace.FLOOR, SlimeSpawnRules.preventionState((BlockItem) Items.OAK_BUTTON)
                .getValue(FaceAttachedHorizontalDirectionalBlock.FACE));
        assertFalse(SlimeSpawnRules.preventsSpawning(EmptyBlockGetter.INSTANCE, BlockPos.ZERO,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)));
        assertTrue(SlimeSpawnRules.preventsSpawning(EmptyBlockGetter.INSTANCE, BlockPos.ZERO,
                Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)));
        assertTrue(SlimeSpawnRules.preventionState((BlockItem) Items.OAK_LEAVES)
                .getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT));
    }

    @Test
    void sharedSpawnCheckRejectsNearbyWallsAndLowCeilings() {
        assertTrue(SlimeSpawnRules.isSpawnPositionOk(level(Map.of()), BlockPos.ZERO));
        for (BlockPos obstruction : List.of(new BlockPos(1, 0, 0), new BlockPos(-1, 0, 0),
                new BlockPos(0, 0, 1), new BlockPos(0, 0, -1), new BlockPos(0, 2, 0))) {
            assertFalse(SlimeSpawnRules.isSpawnPositionOk(
                    level(Map.of(obstruction, Blocks.STONE.defaultBlockState())), BlockPos.ZERO), obstruction.toString());
        }
        // 碰撞箱跨区块读取邻接方块，不能在边缘只检查脚部所在区块。
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(Map.of(
                new BlockPos(16, 0, 15), Blocks.STONE.defaultBlockState())), new BlockPos(15, 0, 15)));
    }

    @Test
    void sharedSpawnCheckHonorsGroundAndExistingPreventionCollision() {
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(Map.of(
                BlockPos.ZERO.below(), Blocks.GLASS.defaultBlockState())), BlockPos.ZERO));
        assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(Map.of(
                BlockPos.ZERO, Blocks.RED_CARPET.defaultBlockState())), BlockPos.ZERO));
    }

    @Test
    void followsCurrentSpawnPreventionTagsWithoutCachingMaterialResults() {
        Map<TagKey<Block>, List<Holder<Block>>> original = new HashMap<>();
        Registry.BLOCK.getTags().forEach(tag -> original.put(tag.getFirst(), tag.getSecond().stream().toList()));
        Map<TagKey<Block>, List<Holder<Block>>> changed = new HashMap<>(original);
        // 单元测试未加载数据包；显式模拟同步后的标签，并验证重载能改变可选材料。
        changed.put(BlockTags.PREVENT_MOB_SPAWNING_INSIDE, List.of(
                holder(Blocks.RAIL), holder(Blocks.TORCH)));
        try {
            reloadTags(changed);
            assertTrue(SlimeSpawnRules.supportsPrevention(Items.RAIL));
            assertFalse(SlimeSpawnRules.isSpawnPositionOk(level(Map.of(
                    BlockPos.ZERO, Blocks.RAIL.defaultBlockState())), BlockPos.ZERO));
            assertTrue(SlimeSpawnRules.isSpawnPositionOk(level(Map.of(
                    BlockPos.ZERO.east(), Blocks.RAIL.defaultBlockState())), BlockPos.ZERO));
            assertTrue(SlimeSpawnRules.supportsPrevention(Items.TORCH));
            changed.put(BlockTags.PREVENT_MOB_SPAWNING_INSIDE, List.of(holder(Blocks.RAIL)));
            reloadTags(changed);
            assertFalse(SlimeSpawnRules.supportsPrevention(Items.TORCH));
        } finally {
            reloadTags(original);
        }
    }

    /** 1.19.2 没有 prepareTagReload，标签热重载通过 resetTags 与 bindTags 模拟。 */
    private static void reloadTags(Map<TagKey<Block>, List<Holder<Block>>> tags) {
        Registry.BLOCK.resetTags();
        Registry.BLOCK.bindTags(tags);
    }

    /** 1.19.2 的 bindTags 只接受注册表中的 Holder.Reference，不能使用直接包装的 Holder。 */
    private static Holder<Block> holder(Block block) {
        return Registry.BLOCK.getHolderOrThrow(Registry.BLOCK.getResourceKey(block).orElseThrow());
    }

    private static LevelReader level(Map<BlockPos, BlockState> blocks) {
        BlockGetter ground = new BlockGetter() {
            @Override public BlockState getBlockState(BlockPos pos) {
                return blocks.getOrDefault(pos, (pos.getY() < 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState());
            }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public int getHeight() { return 384; }
            @Override public int getMinBuildHeight() { return -64; }
        };
        WorldBorder border = new WorldBorder();
        return (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[]{LevelReader.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> ground.getBlockState((BlockPos) args[0]);
                    case "getFluidState" -> ground.getFluidState((BlockPos) args[0]);
                    case "getBlockEntity" -> null;
                    case "getChunkForCollisions" -> ground;
                    case "getWorldBorder" -> border;
                    case "getMinBuildHeight" -> ground.getMinBuildHeight();
                    case "getHeight" -> args != null && args.length == 0 ? ground.getHeight() : 384;
                    default -> {
                        if (method.isDefault()) yield InvocationHandler.invokeDefault(proxy, method, args);
                        // 查询实体等额外条件会使测试失败，确保显示不会受临时经过的生物影响。
                        throw new AssertionError("Unexpected world query: " + method.getName());
                    }
                });
    }
}
