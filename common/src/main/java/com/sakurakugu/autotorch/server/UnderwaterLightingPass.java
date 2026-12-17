package com.sakurakugu.autotorch.server;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;

final class UnderwaterLightingPass {
    private static final int PLACEMENT_SEARCH_SCAN_COST = 129;
    private final ServerLevel level;
    private final AreaZone selection;
    private final BlockPos min;
    private final int sizeX;
    private final int sizeZ;
    private final long volume;
    private final AreaZoneIndex exclusions;
    private final Set<ResourceLocation> excludedBiomes;
    private final BlockItem item;
    private final BlockState state;
    private final int threshold;
    private final boolean undergroundOnly;
    private final boolean consume;
    private final boolean shallowUnderwater;
    private final LightingTaskResult history;
    private long scanned;
    private int placed;
    private int skippedUnloaded;

    UnderwaterLightingPass(ServerLevel level, AreaZone selection, BlockPos min, BlockPos max,
            AreaZoneIndex exclusions, BlockItem item, List<String> excludedBiomes,
            int threshold, boolean undergroundOnly, boolean consume, boolean shallowUnderwater,
            LightingTaskResult history) {
        this.level = level;
        this.selection = selection;
        this.min = min.immutable();
        this.sizeX = max.getX() - min.getX() + 1;
        this.sizeZ = max.getZ() - min.getZ() + 1;
        this.volume = (long) sizeX * sizeZ * (max.getY() - min.getY() + 1);
        this.exclusions = exclusions;
        this.item = item;
        this.state = UnderwaterLightingRules.placementState(item);
        this.excludedBiomes = excludedBiomes.stream().map(ResourceLocation::new).collect(Collectors.toSet());
        this.threshold = threshold;
        this.undergroundOnly = undergroundOnly;
        this.consume = consume;
        this.shallowUnderwater = shallowUnderwater;
        this.history = history;
    }

    Result tick(ServerPlayer player, int scanBudget, int placeBudget) {
        int scans = 0;
        while (!done() && scans < scanBudget && placeBudget > 0) {
            long index = scanned++;
            BlockPos pos = min.offset((int) (index % sizeX), (int) (index / sizeX / sizeZ),
                    (int) (index / sizeX % sizeZ));
            scans++;
            if (!selection.contains(pos) || exclusions.contains(pos)) continue;
            if (!loaded(pos)) {
                skippedUnloaded++;
                continue;
            }
            // 一格深的浅水没有“下方仍是水”的暗点；只对这层浅水放开，避免深水底层重复扫描导致加密放置。
            if (!water(pos) || (!water(pos.below()) && (!shallowUnderwater || water(pos.above()))) || excludedBiome(pos)
                    || level.getBrightness(LightLayer.BLOCK, pos) > threshold
                    || undergroundOnly && level.getBrightness(LightLayer.SKY, pos) > 0) continue;
            scans += PLACEMENT_SEARCH_SCAN_COST;
            Placement placement = findPlacement(player, pos);
            if (placement == null) {
                continue;
            }
            if (consume && !hasItem(player)) {
                return new Result(scans, 0, true);
            }
            BlockState before = level.getBlockState(placement.pos());
            if (!level.setBlock(placement.pos(), placement.state(), 3)) continue;
            history.record(placement.pos(), before, placement.state(), item, consume, "underwater");
            if (consume) {
                for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
                    ItemStack stack = player.inventory.getItem(slot);
                    if (stack.getItem() == item) {
                        stack.shrink(1);
                        player.inventory.setChanged();
                        break;
                    }
                }
            }
            placed++;
            return new Result(scans, 1, false);
        }
        return new Result(scans, 0, false);
    }

    private Placement findPlacement(ServerPlayer player, BlockPos darkPos) {
        Placement best = null;
        int bestRank = Integer.MAX_VALUE;
        for (BlockPos raw : BlockPos.betweenClosed(darkPos.offset(-4, -4, -4), darkPos.offset(4, 4, 4))) {
            // 可变坐标读取父类字段时距离可能失真，先用不可变坐标计算曼哈顿距离。
            if (raw.immutable().distManhattan(darkPos) > 4) continue;
            // 水面位置优先下沉一格，让照明方块完全没入水中，避免露出水面。
            BlockPos candidate = UnderwaterLightingRules.submergedPlacement(raw.immutable(),
                    this::water, pos -> level.getBlockState(pos).isAir());
            if (!selection.contains(candidate)
                    || exclusions.contains(candidate) || !loaded(candidate) || !water(candidate)
                    || excludedBiome(candidate) || !level.mayInteract(player, candidate)
                    || undergroundOnly && level.getBrightness(LightLayer.SKY, candidate) > 0) continue;
            BlockState placedState = state;
            if (!placedState.canSurvive(level, candidate) && state.hasProperty(BlockStateProperties.HANGING)) {
                placedState = state.setValue(BlockStateProperties.HANGING, true);
            }
            if (!placedState.canSurvive(level, candidate)
                    || !level.isUnobstructed(placedState, candidate, CollisionContext.empty())) continue;
            int rank = candidateRank(candidate);
            if (rank < bestRank) {
                bestRank = rank;
                best = new Placement(candidate.immutable(), placedState);
                if (rank == 0) break;
            }
        }
        return best;
    }

    /** 排名越小越优先：先保证完全没入水中，其次优先贴边，避免照明方块悬在水面中间。 */
    private int candidateRank(BlockPos pos) {
        boolean exposed = level.getBlockState(pos.above()).isAir();
        return (exposed ? 4 : 0) + (touchesBoundary(pos) ? 0 : 1);
    }

    private boolean touchesBoundary(BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = pos.relative(direction);
            if (loaded(neighbor) && level.getBlockState(neighbor).isFaceSturdy(level, neighbor, direction.getOpposite())) {
                return true;
            }
        }
        return false;
    }

    private boolean water(BlockPos pos) {
        return pos.getY() >= 0 && pos.getY() < 256 && level.getBlockState(pos).getBlock() == Blocks.WATER
                && level.getFluidState(pos).isSource();
    }

    private boolean excludedBiome(BlockPos pos) {
        return excludedBiomes.contains(Registry.BIOME.getKey(level.getBiome(pos)));
    }

    private boolean loaded(BlockPos pos) {
        return level.hasChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    boolean done() { return scanned >= volume; }
    long scanned() { return scanned; }
    long volume() { return volume; }
    int placed() { return placed; }
    String itemId() { return Registry.ITEM.getKey(item).toString(); }
    Component itemName() { return new ItemStack(item).getHoverName(); }

    void report(ServerPlayer player) {
        player.displayClientMessage(new TranslatableComponent("message.autotorch.underwater_summary",
                placed, itemName(), skippedUnloaded, excludedBiomes.size()), false);
    }

    private boolean hasItem(ServerPlayer player) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            if (player.inventory.getItem(slot).getItem() == item) return true;
        }
        return false;
    }

    private static final class Placement {
        private final BlockPos pos;
        private final BlockState state;

        Placement(BlockPos pos, BlockState state) {
            this.pos = pos;
            this.state = state;
        }

        BlockPos pos() { return pos; }
        BlockState state() { return state; }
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
