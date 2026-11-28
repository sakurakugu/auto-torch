package com.sakurakugu.autotorch;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntitySpawnPlacementRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.fluid.IFluidState;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.state.properties.AttachFace;
import net.minecraft.state.properties.BlockStateProperties;
import net.minecraft.state.properties.SlabType;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.shapes.IBooleanFunction;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.world.IBlockReader;
import net.minecraft.world.World;
import net.minecraft.world.WorldEntitySpawner;

/** 显示与任务共用的地下史莱姆规则，以及根据方块状态判定的防生成材料。 */
public final class SlimeSpawnRules {
    /** 原版史莱姆生成时按两格宽计算的碰撞箱半宽。 */
    private static final double SLIME_HALF_SIZE = 1.02D;
    /** 史莱姆碰撞箱高度，盖住脚部与头部的两格空间。 */
    private static final double SLIME_HEIGHT = 2.04D;

    private SlimeSpawnRules() {
    }

    /** 与原版 WorldgenRandom.seedSlimeChunk 完全一致的史莱姆区块判定。 */
    public static boolean isSlimeChunk(int chunkX, int chunkZ, long seed) {
        // int 乘法按原版溢出规则计算，再与盐值异或，保证与原版区块判定一致。
        long value = seed + (long) (chunkX * chunkX * 4987142) + (long) (chunkX * 5947611)
                + (long) (chunkZ * chunkZ) * 4392871L + (long) (chunkZ * 389711) ^ 987234911L;
        return new java.util.Random(value).nextInt(10) == 0;
    }

    public static boolean isSlimeChunk(BlockPos pos, long seed) {
        return isSlimeChunk(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16), seed);
    }

    /** 显示与铺设共用的生成空间检查：原版 ON_GROUND 位置判定，外加史莱姆碰撞箱无方块阻挡。 */
    public static boolean isSpawnPositionOk(World level, BlockPos pos) {
        if (!WorldEntitySpawner.canCreatureTypeSpawnAtLocation(
                EntitySpawnPlacementRegistry.SpawnPlacementType.ON_GROUND, level, pos, EntityType.SLIME)) {
            return false;
        }
        return !hasBlockCollision(level, slimeBox(pos));
    }

    public static boolean supportsPrevention(Item item) {
        if (!(item instanceof ItemBlock)) return false;
        // 物品列表使用石质平地预览；不缓存结果，保证注册表重载后能重新筛选。
        return preventsSpawning(new GroundPreview(), new BlockPos(0, 0, 0), preventionState((ItemBlock) item));
    }

    /** 按地面覆盖方式放置，避免默认贴墙按钮无法存活或上半砖把生成面抬到上一格。 */
    public static IBlockState preventionState(ItemBlock item) {
        IBlockState state = item.getBlock().getDefaultState();
        // 1.13 已改用通用状态属性，模组方块不必继承原版台阶或按钮类。
        if (state.has(BlockStateProperties.SLAB_TYPE)) {
            state = state.with(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM);
        }
        if (state.has(BlockStateProperties.FACE)) {
            state = state.with(BlockStateProperties.FACE, AttachFace.FLOOR);
        }
        if (state.has(BlockStateProperties.WATERLOGGED)) {
            state = state.with(BlockStateProperties.WATERLOGGED, Boolean.FALSE);
        }
        if (state.has(BlockStateProperties.PERSISTENT)) {
            state = state.with(BlockStateProperties.PERSISTENT, Boolean.TRUE);
        }
        return state;
    }

    /** 在给定视图中模拟放置目标状态，既阻止原位置生成，也不能把生成面抬到上一格。 */
    public static boolean preventsSpawning(IBlockReader level, BlockPos pos, IBlockState state) {
        try {
            Material material = state.getMaterial();
            if (material == Material.AIR || material.isLiquid()) return false;
            // 顶部会形成新生成面的方块（整格不透明方块、上半砖）等于把刷怪位置抬高了一格。
            if (state.isTopSolid()) return false;
            // 其余材料依靠自身碰撞阻止生成；铁轨、火把等无碰撞方块不会通过。
            VoxelShape shape = state.getCollisionShape(level, pos);
            if (shape.isEmpty()) return false;
            VoxelShape slimeShape = VoxelShapes.create(
                    slimeBox(pos).offset(-pos.getX(), -pos.getY(), -pos.getZ()));
            return VoxelShapes.compare(shape, slimeShape, IBooleanFunction.AND);
        } catch (RuntimeException exception) {
            // 部分模组方块依赖具体世界或方块实体；无法确认有效时不提供该材料。
            return false;
        }
    }

    private static AxisAlignedBB slimeBox(BlockPos pos) {
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        return new AxisAlignedBB(
                centerX - SLIME_HALF_SIZE, pos.getY(), centerZ - SLIME_HALF_SIZE,
                centerX + SLIME_HALF_SIZE, pos.getY() + SLIME_HEIGHT, centerZ + SLIME_HALF_SIZE);
    }

    /** 逐格比较碰撞形状，史莱姆碰撞箱会跨区块读取邻接方块。 */
    private static boolean hasBlockCollision(IBlockReader level, AxisAlignedBB box) {
        int minX = (int) Math.floor(box.minX);
        int maxX = (int) Math.floor(box.maxX);
        int minY = (int) Math.floor(box.minY);
        int maxY = (int) Math.floor(box.maxY);
        int minZ = (int) Math.floor(box.minZ);
        int maxZ = (int) Math.floor(box.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
                    if (shape.isEmpty()) continue;
                    VoxelShape local = VoxelShapes.create(box.offset(-x, -y, -z));
                    if (VoxelShapes.compare(shape, local, IBooleanFunction.AND)) return true;
                }
            }
        }
        return false;
    }

    /** 材料预览按标准平地计算，与玩家当前站位和附近暂时存在的生物无关。 */
    private static final class GroundPreview implements IBlockReader {
        private static final IBlockState STONE = Blocks.STONE.getDefaultState();
        private static final IBlockState AIR = Blocks.AIR.getDefaultState();

        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            return null;
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            return pos.getY() < 0 ? STONE : AIR;
        }

        @Override
        public IFluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }
    }
}
