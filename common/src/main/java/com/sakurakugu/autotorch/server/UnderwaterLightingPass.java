package com.sakurakugu.autotorch.server;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraftforge.common.util.ForgeDirection;
import com.sakurakugu.autotorch.compat.WorldAccess;
import com.sakurakugu.autotorch.compat.ItemIds;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.WorldServer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.util.ChatComponentTranslation;
import com.sakurakugu.autotorch.LegacyBiomeIds;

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
    private final Block state;
    private final int threshold;
    private final boolean undergroundOnly;
    private final boolean consume;
    private long scanned;
    private int placed;
    private int skippedUnloaded;
    private int unsupported;

    UnderwaterLightingPass(WorldServer level, AreaZone selection, BlockPos min, BlockPos max,
            AreaZoneIndex exclusions, ItemBlock item, List<String> excludedBiomes,
            int threshold, boolean undergroundOnly, boolean consume) {
        this.level = level;
        this.selection = selection;
        this.min = min;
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
            if (!water(pos) || !water(pos.down()) || excludedBiome(pos)
                    || WorldAccess.blockLight(level, pos) > threshold
                    || undergroundOnly && WorldAccess.skyLight(level, pos) > 0) continue;
            scans += PLACEMENT_SEARCH_SCAN_COST;
            BlockPos placement = findPlacement(player, pos);
            if (placement == null) {
                unsupported++;
                continue;
            }
            int slot = inventorySlot(player);
            if (consume && slot < 0) return new Result(scans, 0, true);
            if (!WorldAccess.setBlock(level, placement, state, 0, 3)) continue;
            if (consume) {
                player.inventory.decrStackSize(slot, 1);
                player.inventory.markDirty();
            }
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
                            this::water, position -> WorldAccess.isAir(level, position));
                    if (!selection.contains(candidate) || exclusions.contains(candidate) || !loaded(candidate)
                            || !water(candidate) || excludedBiome(candidate)
                            || !player.canPlayerEdit(candidate.getX(), candidate.getY(), candidate.getZ(), 1, new ItemStack(item))
                            || !level.canMineBlock(player, candidate.getX(), candidate.getY(), candidate.getZ())
                            || undergroundOnly && WorldAccess.skyLight(level, candidate) > 0) continue;
                    if (!state.canPlaceBlockAt(level, candidate.getX(), candidate.getY(), candidate.getZ())
                            || !level.checkNoEntityCollision(AxisAlignedBB.getBoundingBox(candidate.getX(), candidate.getY(), candidate.getZ(), candidate.getX() + 1, candidate.getY() + 1, candidate.getZ() + 1))) continue;
                    int distance = Math.abs(offsetX) + Math.abs(offsetY) + Math.abs(offsetZ);
                    int rank = ((WorldAccess.isAir(level, candidate.up()) ? 4 : 0) + (touchesBoundary(candidate) ? 0 : 1)) * 5 + distance;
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

    private boolean touchesBoundary(BlockPos pos) {
        for (ForgeDirection direction : ForgeDirection.VALID_DIRECTIONS) {
            BlockPos neighbor = pos.add(direction.offsetX, direction.offsetY, direction.offsetZ);
            if (loaded(neighbor) && level.isSideSolid(neighbor.getX(), neighbor.getY(), neighbor.getZ(), direction.getOpposite())) return true;
        }
        return false;
    }

    private boolean water(BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= 256 || !loaded(pos)) return false;
        Block water = WorldAccess.block(level, pos);
        return (water == Blocks.water || water == Blocks.flowing_water)
                && level.getBlockMetadata(pos.getX(), pos.getY(), pos.getZ()) == 0;
    }

    private boolean excludedBiome(BlockPos pos) {
        ResourceLocation id = LegacyBiomeIds.idOf(level.getBiomeGenForCoords(pos.getX(), pos.getZ()));
        return id != null && excludedBiomes.contains(id.toString());
    }

    private boolean loaded(BlockPos pos) { return level.getChunkProvider().chunkExists(pos.getX() >> 4, pos.getZ() >> 4); }
    boolean done() { return scanned >= volume; }
    long scanned() { return scanned; }
    long volume() { return volume; }
    int placed() { return placed; }
    String itemId() { return ItemIds.idOf(item); }
    String itemName() { return new ItemStack(item).getDisplayName(); }
    void report(EntityPlayerMP player) {
        LightingTaskManager.sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.underwater_summary",
                placed, itemName(), skippedUnloaded, unsupported), false);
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
