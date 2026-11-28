package com.sakurakugu.autotorch;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCarpet;
import net.minecraft.block.BlockHopper;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EnumCreatureType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.SpawnerAnimals;
import net.minecraft.world.World;

/**
 * 显示与任务共用的地下史莱姆规则，以及按 1.7.10 默认元数据判定的防生成材料。
 * 1.7.10 没有方块状态与标签系统，这里用原版生成检查与方块材质的等价写法。
 */
public final class SlimeSpawnRules {
    /** 1.7.10 大史莱姆为 0.6 × 尺寸 4，比 1.8 起的 0.51 缩放更大。 */
    private static final double SLIME_WIDTH = 2.4D;
    private static final double SLIME_HEIGHT = 2.4D;

    private SlimeSpawnRules() {
    }

    /** 与 vanilla WorldgenRandom.seedSlimeChunk 完全一致的种子公式（int 乘法按原版溢出规则）。 */
    public static boolean isSlimeChunk(int chunkX, int chunkZ, long seed) {
        long value = seed + (long) (chunkX * chunkX * 4987142) + (long) (chunkX * 5947611)
                + (long) (chunkZ * chunkZ) * 4392871L + (long) (chunkZ * 389711) ^ 987234911L;
        return new Random(value).nextInt(10) == 0;
    }

    public static boolean isSlimeChunk(BlockPos pos, long seed) {
        return isSlimeChunk(Math.floorDiv(pos.getX(), 16), Math.floorDiv(pos.getZ(), 16), seed);
    }

    /** 显示与铺设共用的生成空间检查；只检查方块与液体，忽略暂时经过的实体。 */
    public static boolean isSpawnPositionOk(World world, BlockPos pos) {
        // 原版怪物生成位置检查：脚下为可站立的实心面，脚部与头部不是整格固体且脚部不是液体。
        if (!SpawnerAnimals.canCreatureTypeSpawnAtLocation(EnumCreatureType.monster,
                world, pos.getX(), pos.getY(), pos.getZ())) {
            return false;
        }
        AxisAlignedBB bounds = slimeBounds(pos);
        // EntityLiving.getCanSpawnHere 同时要求碰撞箱内没有液体与方块碰撞。
        return !world.isAnyLiquid(bounds) && !hasBlockCollision(world, bounds);
    }

    /** 1.7.10 没有方块状态，台阶/楼梯等默认元数据 0 就是地面覆盖形态（下半砖/下半楼梯）。 */
    public static int preventionMetadata() {
        return 0;
    }

    /** 防生成材料筛选：放置后必须挡住史莱姆碰撞箱，且不能把生成面抬到上一格。 */
    public static boolean supportsPrevention(Item item) {
        if (!(item instanceof ItemBlock)) return false;
        return preventsSpawning(((ItemBlock) item).field_150939_a);
    }

    /** 1.7.10 没有方块状态，按放置物品的默认元数据 0 判定。 */
    public static boolean preventsSpawning(Block block) {
        if (block == null) return false;
        Material material = block.getMaterial();
        if (material == Material.air || material.isLiquid()) return false;
        if (formsSpawnSurface(block)) return false;
        // 地毯使用 MaterialLogic，但默认下半形态有碰撞；其余无碰撞装饰方块（火把、铁轨、
        // 按钮、拉杆、红石线、花草、雪片等）的材质不阻挡移动，会在这里被排除。
        return block instanceof BlockCarpet || material.blocksMovement();
    }

    /** 对应 Forge 的 Block.isSideSolid(..., UP) 在默认元数据 0 下的结果：顶部是否会形成新的生成面。 */
    private static boolean formsSpawnSurface(Block block) {
        // 默认元数据 0 是下半砖、下半楼梯或一层薄雪，顶部不构成可站立的生成面。
        if (block instanceof BlockSlab || block instanceof BlockStairs || block instanceof BlockSnow) {
            return false;
        }
        // 漏斗顶面按原版是可站立面。
        if (block instanceof BlockHopper) return true;
        return block.isNormalCube();
    }

    private static AxisAlignedBB slimeBounds(BlockPos pos) {
        double half = SLIME_WIDTH / 2.0D;
        double centerX = pos.getX() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        return AxisAlignedBB.getBoundingBox(centerX - half, pos.getY(), centerZ - half,
                centerX + half, pos.getY() + SLIME_HEIGHT, centerZ + half);
    }

    /** 只收集方块碰撞箱，避免暂时路过的实体让生成位置被永久漏掉。 */
    private static boolean hasBlockCollision(World world, AxisAlignedBB bounds) {
        int minX = (int) Math.floor(bounds.minX);
        int maxX = (int) Math.floor(bounds.maxX);
        int minY = (int) Math.floor(bounds.minY);
        int maxY = (int) Math.floor(bounds.maxY);
        int minZ = (int) Math.floor(bounds.minZ);
        int maxZ = (int) Math.floor(bounds.maxZ);
        List<AxisAlignedBB> boxes = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    // 未加载区块不参与判定，调用方会在需要时跳过整个位置。
                    if (!world.blockExists(x, y, z)) continue;
                    Block block = world.getBlock(x, y, z);
                    if (block.getMaterial() == Material.air) continue;
                    boxes.clear();
                    block.addCollisionBoxesToList(world, x, y, z, bounds, boxes, null);
                    if (!boxes.isEmpty()) return true;
                }
            }
        }
        return false;
    }
}
