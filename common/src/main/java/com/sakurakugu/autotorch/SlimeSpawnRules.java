package com.sakurakugu.autotorch;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

/** 显示与任务共用的地下史莱姆规则，以及根据方块状态判定的防生成材料。 */
public final class SlimeSpawnRules {
    private SlimeSpawnRules() {
    }

    public static boolean isSlimeChunk(int chunkX, int chunkZ, long seed) {
        return WorldgenRandom.seedSlimeChunk(chunkX, chunkZ, seed, 987234911L).nextInt(10) == 0;
    }

    public static boolean isSlimeChunk(BlockPos pos, long seed) {
        return isSlimeChunk(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16), seed);
    }

    /** 显示与铺设共用生成空间检查，只检查方块，忽略暂时经过的实体。 */
    public static boolean isSpawnPositionOk(LevelReader level, BlockPos pos) {
        // 1.18.2 没有 noBlockCollision：用方块碰撞列表判断，史莱姆碰撞箱比一格宽必须查邻接方块。
        return NaturalSpawner.isSpawnPositionOk(SpawnPlacements.Type.ON_GROUND, level, pos, EntityType.SLIME)
                && !level.getBlockCollisions(null,
                        EntityType.SLIME.getAABB(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D))
                        .iterator().hasNext();
    }

    public static boolean supportsPrevention(Item item) {
        if (!(item instanceof BlockItem blockItem)) {
            return false;
        }
        // 物品列表使用石质平地预览；不缓存结果，保证数据包标签重载后能重新筛选。
        return preventsSpawning(new GroundPreview(), BlockPos.ZERO, preventionState(blockItem));
    }

    /** 按地面覆盖方式放置，避免默认墙面按钮无法存活或上半砖形成新的生成面。 */
    public static BlockState preventionState(BlockItem item) {
        BlockState state = item.getBlock().defaultBlockState();
        // 使用通用状态属性，模组方块不必继承原版台阶或按钮类。
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) {
            state = state.setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        }
        if (state.hasProperty(BlockStateProperties.ATTACH_FACE)) {
            state = state.setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR);
        }
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        if (state.hasProperty(BlockStateProperties.PERSISTENT)) {
            state = state.setValue(BlockStateProperties.PERSISTENT, true);
        }
        return state;
    }

    /** 在只读视图中模拟目标状态，既阻止原位置生成，也不能把生成面抬到上一格。 */
    public static boolean preventsSpawning(BlockGetter level, BlockPos pos, BlockState state) {
        try {
            if (state.isAir() || !state.getFluidState().isEmpty()) {
                return false;
            }
            BlockGetter placed = new PlacementView(level, pos, state);
            if (state.isValidSpawn(placed, pos, EntityType.SLIME)) {
                return false;
            }
            if (!NaturalSpawner.isValidEmptySpawnBlock(placed, pos, state, state.getFluidState(), EntityType.SLIME)) {
                return true;
            }
            // 地毯等依靠碰撞阻止生成；火把等无碰撞、只提供亮度的方块不会通过。
            return Shapes.joinIsNotEmpty(state.getCollisionShape(placed, pos),
                    Shapes.create(EntityType.SLIME.getAABB(0.5D, 0.0D, 0.5D)), BooleanOp.AND);
        } catch (RuntimeException exception) {
            // 部分模组方块依赖具体世界或方块实体；无法确认有效时不提供该材料。
            return false;
        }
    }

    /** 替换单个位置的只读视图，不向世界写入临时方块。 */
    private record PlacementView(BlockGetter original, BlockPos position, BlockState state) implements BlockGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            return position.equals(pos) ? state : original.getBlockState(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return position.equals(pos) ? null : original.getBlockEntity(pos);
        }

        @Override
        public int getHeight() {
            return original.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return original.getMinBuildHeight();
        }
    }

    /** 材料列表按标准平地预览，与玩家当前站位和附近暂时存在的生物无关。 */
    private record GroundPreview() implements BlockGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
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
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }
}
