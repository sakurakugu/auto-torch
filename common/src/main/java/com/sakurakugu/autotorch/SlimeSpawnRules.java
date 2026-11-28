package com.sakurakugu.autotorch;

import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.BlockButton;
import net.minecraft.block.BlockDirectional;
import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockRailBase;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldType;
import net.minecraft.world.biome.Biome;

/**
 * 显示与任务共用的地下史莱姆规则，以及根据方块状态判定的防生成材料。
 * 老版本没有原版的“阻止生成”方块标签，这里按 1.9.4 原版刷怪规则做等价实现：
 * 生成位置脚下必须是完整不透明面、脚部与头部不阻挡生成，且史莱姆碰撞箱内没有方块碰撞。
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

    /** 显示与铺设共用生成空间检查，只检查方块，忽略暂时经过的实体。 */
    public static boolean isSpawnPositionOk(IBlockAccess level, BlockPos pos) {
        BlockPos floorPos = pos.down();
        IBlockState floor = level.getBlockState(floorPos);
        // 对应原版 ON_GROUND 生成面：脚下必须是完整不透明方块，且不是基岩或屏障。
        if (!floor.isFullyOpaque()) {
            return false;
        }
        Block floorBlock = floor.getBlock();
        if (floorBlock == Blocks.BEDROCK || floorBlock == Blocks.BARRIER) {
            return false;
        }
        if (!isValidEmptySpawnBlock(level.getBlockState(pos))
                || !isValidEmptySpawnBlock(level.getBlockState(pos.up()))) {
            return false;
        }
        // 对应实体生成时的 isNotColliding：史莱姆碰撞箱内不能有方块碰撞。
        return !collidesWithBlocks(level, slimeBox(pos));
    }

    public static boolean supportsPrevention(Item item) {
        if (!(item instanceof ItemBlock)) {
            return false;
        }
        // 物品列表使用石质平地预览；不缓存结果，保证模组注册表变化后能重新筛选。
        return preventsSpawning(new GroundPreview(), BlockPos.ORIGIN, preventionState((ItemBlock) item));
    }

    /** 按地面覆盖方式放置，避免默认墙面按钮无法存活或上半砖形成新的生成面。 */
    public static IBlockState preventionState(ItemBlock item) {
        Block block = item.getBlock();
        IBlockState state = block.getDefaultState();
        // 1.9.4 没有通用方块状态属性：台阶默认就是下半，按钮需要显式取地面安装，树叶取不腐烂状态。
        if (block instanceof BlockButton) {
            state = state.withProperty(BlockDirectional.FACING, EnumFacing.UP);
        }
        if (block instanceof BlockLeaves) {
            state = state.withProperty(BlockLeaves.DECAYABLE, Boolean.FALSE)
                    .withProperty(BlockLeaves.CHECK_DECAY, Boolean.FALSE);
        }
        return state;
    }

    /** 在只读视图中模拟目标状态，既阻止原位置生成，也不能把生成面抬到上一格。 */
    public static boolean preventsSpawning(IBlockAccess level, BlockPos pos, IBlockState state) {
        try {
            if (state.getMaterial() == Material.AIR || state.getMaterial().isLiquid()) {
                return false;
            }
            IBlockAccess placed = new PlacementView(level, pos, state);
            // 放置后该位置仍能生成史莱姆，说明材料没有阻止生成（例如铁轨、火把）。
            if (isSpawnPositionOk(placed, pos)) {
                return false;
            }
            // 放置后上一格成为新的生成面，说明材料把生成面抬高了（整格实心方块）。
            return !isSpawnPositionOk(placed, pos.up());
        } catch (RuntimeException exception) {
            // 部分模组方块依赖具体世界或方块实体；无法确认有效时不提供该材料。
            return false;
        }
    }

    /** 原版空生成位置判定：不是完整方块、不提供红石信号、非液体、非铁轨。 */
    private static boolean isValidEmptySpawnBlock(IBlockState state) {
        return !state.isBlockNormalCube() && !state.canProvidePower()
                && !state.getMaterial().isLiquid() && !BlockRailBase.isRailBlock(state);
    }

    private static AxisAlignedBB slimeBox(BlockPos pos) {
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        return new AxisAlignedBB(
                centerX - SLIME_HALF_WIDTH, pos.getY(), centerZ - SLIME_HALF_WIDTH,
                centerX + SLIME_HALF_WIDTH, pos.getY() + SLIME_HEIGHT, centerZ + SLIME_HALF_WIDTH);
    }

    /** 逐格检查给定碰撞箱与方块碰撞箱是否相交。 */
    private static boolean collidesWithBlocks(IBlockAccess level, AxisAlignedBB box) {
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
                    pos.setPos(x, y, z);
                    IBlockState state = level.getBlockState(pos);
                    AxisAlignedBB collision = collisionBox(state, level, pos);
                    if (collision == null || collision == Block.NULL_AABB) {
                        continue;
                    }
                    if (collision.offset(x, y, z).intersectsWith(box)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 方块碰撞箱：真实世界用 World 版本，材料预览只能用 IBlockAccess 版本。 */
    private static AxisAlignedBB collisionBox(IBlockState state, IBlockAccess level, BlockPos pos) {
        if (level instanceof World) {
            return state.getCollisionBoundingBox((World) level, pos);
        }
        return state.getBoundingBox(level, pos);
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
            return getBlockState(pos).getMaterial() == Material.AIR;
        }

        @Override
        public Biome getBiomeGenForCoords(BlockPos pos) {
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
            return getBlockState(pos).isSideSolid(this, pos, side);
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
            return (pos.getY() < 0 ? Blocks.STONE : Blocks.AIR).getDefaultState();
        }

        @Override
        public boolean isAirBlock(BlockPos pos) {
            return pos.getY() >= 0;
        }

        @Override
        public Biome getBiomeGenForCoords(BlockPos pos) {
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
            return getBlockState(pos).isSideSolid(this, pos, side);
        }
    }
}
