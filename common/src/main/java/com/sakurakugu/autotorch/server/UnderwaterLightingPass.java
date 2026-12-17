package com.sakurakugu.autotorch.server;

import java.util.HashSet;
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
import net.minecraft.world.EnumLightType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.registries.ForgeRegistries;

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
    private final LightingTaskResult history;
    private long scanned;
    private int placed;
    private int skippedUnloaded;

    UnderwaterLightingPass(WorldServer level, AreaZone selection, BlockPos min, BlockPos max,
            AreaZoneIndex exclusions, ItemBlock item, List<String> excludedBiomes,
            int threshold, boolean undergroundOnly, boolean consume, boolean shallowUnderwater,
            LightingTaskResult history) {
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
                    || level.getLightFor(EnumLightType.BLOCK, pos) > threshold
                    || undergroundOnly && level.getLightFor(EnumLightType.SKY, pos) > 0) continue;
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
            placed++;
            return new Result(scans, 1, false);
        }
        return new Result(scans, 0, false);
    }

    private int inventorySlot(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            if (!stack.isEmpty() && stack.getItem() == item) return slot;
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
                            this::water, pos -> level.getBlockState(pos).getMaterial() == Material.AIR);
                    if (!selection.contains(candidate) || exclusions.contains(candidate) || !loaded(candidate)
                            || !water(candidate) || excludedBiome(candidate)
                            || !player.isAllowEdit()
                            || !level.isBlockModifiable(player, candidate)
                            || undergroundOnly && level.getLightFor(EnumLightType.SKY, candidate) > 0) continue;
                    if (!state.isValidPosition(level, candidate) || !level.checkNoEntityCollision(state, candidate)) continue;
                    int distance = Math.abs(offsetX) + Math.abs(offsetY) + Math.abs(offsetZ);
                    int rank = ((level.getBlockState(candidate.up()).getMaterial() == Material.AIR ? 4 : 0)
                            + (touchesBoundary(candidate) ? 0 : 1)) * 5 + distance;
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
        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos neighbor = pos.offset(direction);
            if (loaded(neighbor) && level.getBlockState(neighbor).getBlockFaceShape(level, neighbor, direction.getOpposite()) == net.minecraft.block.state.BlockFaceShape.SOLID) return true;
        }
        return false;
    }

    private boolean water(BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= 256 || !loaded(pos)) return false;
        IBlockState water = level.getBlockState(pos);
        return water.getBlock() == Blocks.WATER && water.getFluidState().isSource();
    }

    private boolean excludedBiome(BlockPos pos) {
        ResourceLocation id = ForgeRegistries.BIOMES.getKey(level.getBiome(pos));
        return id != null && excludedBiomes.contains(id.toString());
    }

    private boolean loaded(BlockPos pos) { return level.isBlockLoaded(pos); }
    boolean done() { return scanned >= volume; }
    long scanned() { return scanned; }
    long volume() { return volume; }
    int placed() { return placed; }
    String itemId() { return ForgeRegistries.ITEMS.getKey(item).toString(); }
    net.minecraft.util.text.ITextComponent itemName() { return new ItemStack(item).getDisplayName(); }
    void report(EntityPlayerMP player) {
        player.sendStatusMessage(new TextComponentTranslation("message.autotorch.underwater_summary",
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
