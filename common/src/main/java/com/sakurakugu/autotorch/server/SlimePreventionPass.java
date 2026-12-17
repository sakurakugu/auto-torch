package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;

/** 逐格处理地下史莱姆生成面；不依赖亮度、随机生成概率或玩家距离。 */
final class SlimePreventionPass {
    /** 1.15.2 没有 Block.UPDATE_ALL 常量，沿用本分支照明任务的数值。 */
    private static final int UPDATE_ALL = 3;

    private final ServerLevel level;
    private final SlimePreventionArea area;
    private final AreaZoneIndex exclusions;
    private final BlockItem item;
    private final BlockState state;
    private final boolean consume;
    private final LightingTaskResult history;
    private long scanned;
    private int placed;
    private int skippedUnloaded;
    private int blocked;

    SlimePreventionPass(ServerLevel level, AreaZone selection, int minY, int maxY,
            AreaZoneIndex exclusions, BlockItem item, boolean consume, LightingTaskResult history) {
        this.level = level;
        this.exclusions = exclusions;
        this.item = item;
        this.state = SlimeSpawnRules.preventionState(item);
        this.consume = consume;
        this.history = history;
        area = new SlimePreventionArea(selection, minY, maxY,
                (x, z) -> SlimeSpawnRules.isSlimeChunk(x, z, level.getSeed()));
    }

    Result tick(ServerPlayer player, int scanBudget, int placeBudget) {
        int scans = 0;
        int placements = 0;
        while (!done() && scans < scanBudget && placements < placeBudget) {
            BlockPos pos = area.positionAt(scanned++);
            scans++;
            // 排除区可能位于原选区外、扩展后的区块内，不能预先按原选区裁剪。
            if (exclusions.contains(pos)) continue;
            if (!level.hasChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()))) {
                skippedUnloaded++;
                continue;
            }
            // 只检查方块碰撞，避免暂时路过的生物让生成点被永久漏掉。
            if (!SlimeSpawnRules.isSpawnPositionOk(level, pos)) {
                continue;
            }
            if (!isAir(pos) || !state.canSurvive(level, pos)
                    || !SlimeSpawnRules.preventsSpawning(level, pos, state)
                    || !level.mayInteract(player, pos)
                    || !level.isUnobstructed(state, pos, CollisionContext.empty())) {
                blocked++;
                continue;
            }
            if (consume && !hasItem(player)) {
                return new Result(scans, placements, true);
            }
            BlockState before = level.getBlockState(pos);
            if (!level.setBlock(pos, state, UPDATE_ALL)) {
                blocked++;
                continue;
            }
            history.record(pos, before, state, item, consume, "slime_prevention");
            if (consume) {
                consumeItem(player);
            }
            placed++;
            placements++;
        }
        return new Result(scans, placements, false);
    }

    boolean done() { return scanned >= area.volume(); }
    long scanned() { return scanned; }
    long volume() { return area.volume(); }
    int placed() { return placed; }
    Component itemName() { return new ItemStack(item).getHoverName(); }
    String itemId() { return Registry.ITEM.getKey(item).toString(); }

    void report(ServerPlayer player) {
        player.displayClientMessage(new TranslatableComponent("message.autotorch.slime_summary",
                placed, itemName(), skippedUnloaded, blocked), false);
    }

    /** 1.15.2 的映射把 BlockState.isAir() 标为过时，但这个版本没有带参重载。 */
    @SuppressWarnings("deprecation")
    private boolean isAir(BlockPos pos) {
        return level.getBlockState(pos).isAir();
    }

    private boolean hasItem(ServerPlayer player) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            if (player.inventory.getItem(slot).getItem() == item) {
                return true;
            }
        }
        return false;
    }

    private void consumeItem(ServerPlayer player) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            ItemStack stack = player.inventory.getItem(slot);
            if (stack.getItem() == item) {
                stack.shrink(1);
                player.inventory.setChanged();
                return;
            }
        }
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
