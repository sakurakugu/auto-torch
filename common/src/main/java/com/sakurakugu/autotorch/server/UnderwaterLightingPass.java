package com.sakurakugu.autotorch.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.WorldServer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

final class UnderwaterLightingPass {
    private static final int PLACEMENT_SEARCH_SCAN_COST = 129;
    private final WorldServer level;
    private final AreaZone selection;
    private final BlockPos min;
    private final int sizeX;
    private final int sizeZ;
    private final long volume;
    private final AreaZoneIndex exclusions;
    private final Set<String> excludedBiomes;
    private final ItemBlock item;
    private final IBlockState state;
    private final int threshold;
    private final boolean undergroundOnly;
    private final boolean consume;
    private final boolean shallowUnderwater;
    private final int minimumSpacing;
    private final LightingTaskResult history;
    private final Map<Long, List<BlockPos>> placedLights = new HashMap<>();
    private long scanned;
    private int placed;
    private int skippedUnloaded;

    UnderwaterLightingPass(WorldServer level, AreaZone selection, BlockPos min, BlockPos max,
            AreaZoneIndex exclusions, ItemBlock item, List<String> excludedBiomes,
            int threshold, boolean undergroundOnly, boolean consume, boolean shallowUnderwater,
            int minimumSpacing, LightingTaskResult history) {
        this.level = level;
        this.selection = selection;
        this.min = min.toImmutable();
        this.sizeX = max.getX() - min.getX() + 1;
        this.sizeZ = max.getZ() - min.getZ() + 1;
        this.volume = (long) sizeX * sizeZ * (max.getY() - min.getY() + 1);
        this.exclusions = exclusions;
        this.item = item;
        this.state = UnderwaterLightingRules.placementState(item);
        this.excludedBiomes = new HashSet<>(excludedBiomes);
        this.threshold = threshold;
        this.undergroundOnly = undergroundOnly;
        this.consume = consume;
        this.shallowUnderwater = shallowUnderwater;
        this.minimumSpacing = Math.max(1, minimumSpacing);
        this.history = history;
    }

    Result tick(EntityPlayerMP player, int scanBudget, int placeBudget) {
        int scans = 0;
        while (!done() && scans < scanBudget && placeBudget > 0) {
            long index = scanned++;
            BlockPos pos = min.add((int) (index % sizeX), (int) (index / sizeX / sizeZ),
                    (int) (index / sizeX % sizeZ));
            scans++;
            if (!selection.contains(pos) || exclusions.contains(pos)) continue;
            if (!loaded(pos)) {
                skippedUnloaded++;
                continue;
            }
            // 一格深的浅水没有“下方仍是水”的暗点；只对这层浅水放开，避免深水底层重复扫描导致加密放置。
            if (!water(pos) || (!water(pos.down()) && (!shallowUnderwater || water(pos.up()))) || excludedBiome(pos)
                    || level.getLightFor(EnumSkyBlock.BLOCK, pos) > threshold
                    || undergroundOnly && level.getLightFor(EnumSkyBlock.SKY, pos) > 0) continue;
            if (!farEnoughFromLights(pos)) continue;
            scans += PLACEMENT_SEARCH_SCAN_COST;
            BlockPos placement = findPlacement(player, pos);
            if (placement == null) {
                continue;
            }
            int slot = inventorySlot(player);
            if (consume && slot < 0) return new Result(scans, 0, true);
            IBlockState before = level.getBlockState(placement);
            if (!level.setBlockState(placement, state, 3)) continue;
            history.record(placement, before, state, item, consume, "underwater");
            if (consume) {
                player.inventory.decrStackSize(slot, 1);
                player.inventory.markDirty();
            }
            rememberLight(placement);
            placed++;
            return new Result(scans, 1, false);
        }
        return new Result(scans, 0, false);
    }

    private int inventorySlot(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            if (stack != null && stack.stackSize > 0 && stack.getItem() == item) return slot;
        }
        return -1;
    }

    private BlockPos findPlacement(EntityPlayerMP player, BlockPos darkPos) {
        BlockPos best = null;
        int bestRank = Integer.MAX_VALUE;
        for (int offsetX = -4; offsetX <= 4; offsetX++) {
            for (int offsetY = -4; offsetY <= 4; offsetY++) {
                for (int offsetZ = -4; offsetZ <= 4; offsetZ++) {
                    if (Math.abs(offsetX) + Math.abs(offsetY) + Math.abs(offsetZ) > 4) continue;
                    BlockPos candidate = UnderwaterLightingRules.submergedPlacement(darkPos.add(offsetX, offsetY, offsetZ),
                            this::water, level::isAirBlock);
                    if (!selection.contains(candidate) || exclusions.contains(candidate) || !loaded(candidate)
                            || !water(candidate) || excludedBiome(candidate)
                            || !player.canPlayerEdit(candidate, EnumFacing.UP, new ItemStack(item))
                            || !level.isBlockModifiable(player, candidate)
                            || undergroundOnly && level.getLightFor(EnumSkyBlock.SKY, candidate) > 0) continue;
                    if (!item.getBlock().canPlaceBlockAt(level, candidate)
                            || !level.checkNoEntityCollision(state.getCollisionBoundingBox(level, candidate).offset(candidate))) continue;
                    if (!farEnoughFromLights(candidate)) continue;
                    int distance = Math.abs(offsetX) + Math.abs(offsetY) + Math.abs(offsetZ);
                    int rank = ((level.isAirBlock(candidate.up()) ? 4 : 0) + (touchesBoundary(candidate) ? 0 : 1)) * 5 + distance;
                    if (rank < bestRank) {
                        bestRank = rank;
                        best = candidate;
                        if (rank == 0) return best;
                    }
                }
            }
        }
        return best;
    }

    /** 旧版水每格衰减 3 级方块光，按任务配置的间距约束水下灯，避免灯与灯挨得过近。 */
    private boolean farEnoughFromLights(BlockPos pos) {
        if (minimumSpacing <= 1) return true;
        int cellX = Math.floorDiv(pos.getX(), minimumSpacing);
        int cellY = Math.floorDiv(pos.getY(), minimumSpacing);
        int cellZ = Math.floorDiv(pos.getZ(), minimumSpacing);
        long minimumSquared = (long) minimumSpacing * minimumSpacing;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    List<BlockPos> nearby = placedLights.get(cellKey(cellX + dx, cellY + dy, cellZ + dz));
                    if (nearby == null) continue;
                    for (BlockPos other : nearby) {
                        long x = (long) other.getX() - pos.getX();
                        long y = (long) other.getY() - pos.getY();
                        long z = (long) other.getZ() - pos.getZ();
                        if (x * x + y * y + z * z < minimumSquared) return false;
                    }
                }
            }
        }
        return true;
    }

    private void rememberLight(BlockPos pos) {
        if (minimumSpacing <= 1) return;
        int cellX = Math.floorDiv(pos.getX(), minimumSpacing);
        int cellY = Math.floorDiv(pos.getY(), minimumSpacing);
        int cellZ = Math.floorDiv(pos.getZ(), minimumSpacing);
        placedLights.computeIfAbsent(cellKey(cellX, cellY, cellZ), ignored -> new ArrayList<>()).add(pos);
    }

    private static long cellKey(int x, int y, int z) {
        return new BlockPos(x, y, z).toLong();
    }

    private boolean touchesBoundary(BlockPos pos) {
        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos neighbor = pos.offset(direction);
            if (loaded(neighbor) && level.getBlockState(neighbor).isSideSolid(level, neighbor, direction.getOpposite())) return true;
        }
        return false;
    }

    private boolean water(BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= 256 || !loaded(pos)) return false;
        IBlockState water = level.getBlockState(pos);
        return (water.getBlock() == Blocks.WATER || water.getBlock() == Blocks.FLOWING_WATER)
                && water.getValue(BlockLiquid.LEVEL) == 0;
    }

    private boolean excludedBiome(BlockPos pos) {
        ResourceLocation id = ForgeRegistries.BIOMES.getKey(level.getBiomeGenForCoords(pos));
        return id != null && excludedBiomes.contains(id.toString());
    }

    private boolean loaded(BlockPos pos) { return level.getChunkProvider().getLoadedChunk(pos.getX() >> 4, pos.getZ() >> 4) != null; }
    boolean done() { return scanned >= volume; }
    long scanned() { return scanned; }
    long volume() { return volume; }
    int placed() { return placed; }
    String itemId() { return ForgeRegistries.ITEMS.getKey(item).toString(); }
    String itemName() { return new ItemStack(item).getDisplayName(); }
    void report(EntityPlayerMP player) {
        LightingTaskManager.sendSystemMessage(player, new TextComponentTranslation("message.autotorch.underwater_summary",
                placed, itemName(), skippedUnloaded, excludedBiomes.size()), false);
    }

    static final class Result {
        private final int scanned;
        private final int placed;
        private final boolean outOfItems;
        Result(int scanned, int placed, boolean outOfItems) {
            this.scanned = scanned;
            this.placed = placed;
            this.outOfItems = outOfItems;
        }
        int scanned() { return scanned; }
        int placed() { return placed; }
        boolean outOfItems() { return outOfItems; }
    }
}
