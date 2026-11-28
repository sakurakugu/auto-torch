package com.sakurakugu.autotorch;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.BiomeGenBase;

/**
 * 显示与任务共用的地下史莱姆规则，以及根据方块状态判定的防生成材料。
 * 1.8.9 没有原版的“阻止生成”方块标签，这里按该版本原版刷怪规则做等价实现：
 * 生成位置不能是完整不透明方块、脚下需要可站立的实心面，且实体生成时
 * 史莱姆碰撞箱（约 2.04×2.04，以脚部为中心）内不能有方块碰撞。
 */
public final class SlimeSpawnRules {
    /** 原版史莱姆的生成碰撞箱为 2.04×2.04，以脚部为中心。 */
    private static final double SLIME_HALF_WIDTH = 1.02D;
    private static final double SLIME_HEIGHT = 2.04D;

    private SlimeSpawnRules() {
    }

    /** 与原版 WorldgenRandom.seedSlimeChunk 完全一致的种子公式（int 乘法按原版溢出规则）。 */
    public static boolean isSlimeChunk(int chunkX, int chunkZ, long seed) {
        long value = seed + (long) (chunkX * chunkX * 4987142) + (long) (chunkX * 5947611)
                + (long) (chunkZ * chunkZ) * 4392871L + (long) (chunkZ * 389711) ^ 987234911L;
        return new Random(value).nextInt(10) == 0;
    }

    public static boolean isSlimeChunk(BlockPos pos, long seed) {
        return isSlimeChunk(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16), seed);
    }

    /** 真实世界的生成空间检查，碰撞箱使用真实 World 精确计算。 */
    public static boolean isSpawnPositionOk(World level, BlockPos pos) {
        return isSpawnPositionOk(level, pos, level);
    }

    /** 材料预览使用的生成空间检查；没有 World 时碰撞箱按只读视图计算。 */
    public static boolean isSpawnPositionOk(IBlockAccess level, BlockPos pos) {
        return isSpawnPositionOk(level, pos, null);
    }

    private static boolean isSpawnPositionOk(IBlockAccess level, BlockPos pos, World collisionLevel) {
        BlockPos floorPos = pos.down();
        // 对应原版 ON_GROUND 生成面：脚下必须是可站立的实心面，且不是基岩或屏障。
        if (!World.doesBlockHaveSolidTopSurface(level, floorPos)) {
            return false;
        }
        Block floorBlock = level.getBlockState(floorPos).getBlock();
        if (floorBlock == Blocks.bedrock || floorBlock == Blocks.barrier) {
            return false;
        }
        // 脚部与头部不能是完整不透明方块或液体。
        Block feetBlock = level.getBlockState(pos).getBlock();
        Block headBlock = level.getBlockState(pos.up()).getBlock();
        if (feetBlock.isNormalCube() || feetBlock.getMaterial().isLiquid() || headBlock.isNormalCube()) {
            return false;
        }
        // 对应实体生成时的 isNotColliding：史莱姆碰撞箱内不能有方块碰撞。
        return !collidesWithBlocks(level, collisionLevel, slimeBox(pos));
    }

    public static boolean supportsPrevention(Item item) {
        if (!(item instanceof ItemBlock)) {
            return false;
        }
        // 物品列表使用石质平地预览；不缓存结果，保证模组注册表变化后能重新筛选。
        return preventsSpawning(new GroundPreview(), BlockPos.ORIGIN, preventionState((ItemBlock) item), null);
    }

    /** 按地面覆盖方式放置，避免默认墙面按钮无法存活或上半砖形成新的生成面。 */
    public static IBlockState preventionState(ItemBlock item) {
        Block block = item.getBlock();
        IBlockState state = block.getDefaultState();
        // 1.8.9 的台阶默认就是下半，按钮需要显式取地面安装，树叶取不腐烂状态。
        if (block instanceof BlockButton) {
            state = state.withProperty(BlockButton.FACING, EnumFacing.UP);
        }
        if (block instanceof BlockLeaves) {
            state = state.withProperty(BlockLeaves.DECAYABLE, Boolean.FALSE)
                    .withProperty(BlockLeaves.CHECK_DECAY, Boolean.FALSE);
        }
        return state;
    }

    /** 真实世界的连通性检查；World 同时提供精确的方块碰撞箱。 */
    public static boolean preventsSpawning(World level, BlockPos pos, IBlockState state) {
        return preventsSpawning(level, pos, state, level);
    }

    /** 材料筛选使用的只读检查，没有 World 时按只读视图计算碰撞箱。 */
    public static boolean preventsSpawning(IBlockAccess level, BlockPos pos, IBlockState state) {
        return preventsSpawning(level, pos, state, null);
    }

    /** 在只读视图中模拟目标状态，既阻止原位置生成，也不能把生成面抬到上一格。 */
    private static boolean preventsSpawning(IBlockAccess level, BlockPos pos, IBlockState state, World collisionLevel) {
        try {
            Block block = state.getBlock();
            if (block.getMaterial() == Material.air || block.getMaterial().isLiquid()) {
                return false;
            }
            IBlockAccess placed = new PlacementView(level, pos, state);
            // 放置后该位置仍能生成史莱姆，说明材料没有阻止生成（例如铁轨、火把）。
            if (isSpawnPositionOk(placed, pos, collisionLevel)) {
                return false;
            }
            // 放置后上一格成为新的生成面，说明材料把生成面抬高了（整格实心方块）。
            return !isSpawnPositionOk(placed, pos.up(), collisionLevel);
        } catch (RuntimeException exception) {
            // 部分模组方块依赖具体世界或方块实体；无法确认有效时不提供该材料。
            return false;
        }
    }

    private static AxisAlignedBB slimeBox(BlockPos pos) {
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        return new AxisAlignedBB(
                centerX - SLIME_HALF_WIDTH, pos.getY(), centerZ - SLIME_HALF_WIDTH,
                centerX + SLIME_HALF_WIDTH, pos.getY() + SLIME_HEIGHT, centerZ + SLIME_HALF_WIDTH);
    }

    /** 逐格检查给定碰撞箱与方块碰撞箱是否相交。 */
    private static boolean collidesWithBlocks(IBlockAccess level, World collisionLevel, AxisAlignedBB box) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int minX = (int) Math.floor(box.minX);
        int minY = (int) Math.floor(box.minY);
        int minZ = (int) Math.floor(box.minZ);
        int maxX = (int) Math.floor(box.maxX);
        int maxY = (int) Math.floor(box.maxY);
        int maxZ = (int) Math.floor(box.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    pos.set(x, y, z);
                    IBlockState state = level.getBlockState(pos);
                    AxisAlignedBB collision = collisionBox(state, level, collisionLevel, pos);
                    if (collision == null) {
                        continue;
                    }
                    // 1.8.9 的方块碰撞箱已经是世界坐标，不需要再叠加方块位置。
                    if (collision.intersectsWith(box)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 方块碰撞箱：先按只读视图刷新当前形状，再用真实 World（可能为 null）取碰撞箱。 */
    private static AxisAlignedBB collisionBox(
            IBlockState state, IBlockAccess level, World collisionLevel, BlockPos pos) {
        Block block = state.getBlock();
        // 1.8.9 的碰撞形状保存在方块实例上，需要先用 IBlockAccess 刷新。
        block.setBlockBoundsBasedOnState(level, pos);
        return block.getCollisionBoundingBox(collisionLevel, pos, state);
    }

    /** 替换单个位置的只读视图，不向世界写入临时方块。 */
    private static final class PlacementView implements IBlockAccess {
        private final IBlockAccess original;
        private final BlockPos position;
        private final IBlockState state;

        private PlacementView(IBlockAccess original, BlockPos position, IBlockState state) {
            this.original = original;
            this.position = position;
            this.state = state;
        }

        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            return position.equals(pos) ? null : original.getTileEntity(pos);
        }

        @Override
        public int getCombinedLight(BlockPos pos, int lightValue) {
            return original.getCombinedLight(pos, lightValue);
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            return position.equals(pos) ? state : original.getBlockState(pos);
        }

        @Override
        public boolean isAirBlock(BlockPos pos) {
            return getBlockState(pos).getBlock().getMaterial() == Material.air;
        }

        @Override
        public BiomeGenBase getBiomeGenForCoords(BlockPos pos) {
            return original.getBiomeGenForCoords(pos);
        }

        @Override
        public boolean extendedLevelsInChunkCache() {
            return false;
        }

        @Override
        public int getStrongPower(BlockPos pos, EnumFacing direction) {
            return original.getStrongPower(pos, direction);
        }

        @Override
        public WorldType getWorldType() {
            return original.getWorldType();
        }

        @Override
        public boolean isSideSolid(BlockPos pos, EnumFacing side, boolean _default) {
            return getBlockState(pos).getBlock().isSideSolid(this, pos, side);
        }
    }

    /** 材料列表按标准平地预览，与玩家当前站位和附近暂时存在的生物无关。 */
    private static final class GroundPreview implements IBlockAccess {
        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            return null;
        }

        @Override
        public int getCombinedLight(BlockPos pos, int lightValue) {
            return 0;
        }

        @Override
        public IBlockState getBlockState(BlockPos pos) {
            return (pos.getY() < 0 ? Blocks.stone : Blocks.air).getDefaultState();
        }

        @Override
        public boolean isAirBlock(BlockPos pos) {
            return pos.getY() >= 0;
        }

        @Override
        public BiomeGenBase getBiomeGenForCoords(BlockPos pos) {
            return null;
        }

        @Override
        public boolean extendedLevelsInChunkCache() {
            return false;
        }

        @Override
        public int getStrongPower(BlockPos pos, EnumFacing direction) {
            return 0;
        }

        @Override
        public WorldType getWorldType() {
            return WorldType.DEFAULT;
        }

        @Override
        public boolean isSideSolid(BlockPos pos, EnumFacing side, boolean _default) {
            return getBlockState(pos).getBlock().isSideSolid(this, pos, side);
        }
    }
}
