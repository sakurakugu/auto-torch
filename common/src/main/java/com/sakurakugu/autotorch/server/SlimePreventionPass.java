package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.WorldServer;

/** 逐格处理地下史莱姆生成面；不依赖亮度、随机生成概率或玩家距离。 */
final class SlimePreventionPass {
    private static final int UPDATE_ALL = 3;

    private final WorldServer level;
    private final SlimePreventionArea area;
    private final AreaZoneIndex exclusions;
    private final net.minecraft.item.ItemBlock item;
    private final IBlockState state;
    private final boolean consume;
    private final LightingTaskResult history;
    private long scanned;
    private int placed;
    private int skippedUnloaded;
    private int blocked;

    SlimePreventionPass(WorldServer level, AreaZone selection, int minY, int maxY,
            AreaZoneIndex exclusions, net.minecraft.item.ItemBlock item, boolean consume,
            LightingTaskResult history) {
        this.level = level;
        this.exclusions = exclusions;
        this.item = item;
        this.state = SlimeSpawnRules.preventionState(item);
        this.consume = consume;
        this.history = history;
        this.area = new SlimePreventionArea(selection, minY, maxY,
                (x, z) -> SlimeSpawnRules.isSlimeChunk(x.intValue(), z.intValue(), level.getSeed()));
    }

    Result tick(EntityPlayerMP player, int scanBudget, int placeBudget) {
        int scans = 0;
        int placements = 0;
        while (!done() && scans < scanBudget && placements < placeBudget) {
            BlockPos pos = area.positionAt(scanned++);
            scans++;
            // 排除区可能位于原选区外、扩展后的区块内，不能预先按原选区裁剪。
            if (exclusions.contains(pos)) {
                continue;
            }
            if (!level.isBlockLoaded(pos)) {
                skippedUnloaded++;
                continue;
            }
            // 只检查方块碰撞，避免暂时路过的生物让生成点被永久漏掉。
            if (!SlimeSpawnRules.isSpawnPositionOk(level, pos)) {
                continue;
            }
            if (!level.isAirBlock(pos) || !state.getBlock().canPlaceBlockAt(level, pos)
                    || !SlimeSpawnRules.preventsSpawning(level, pos, state)
                    || !level.isBlockModifiable(player, pos)) {
                blocked++;
                continue;
            }
            if (consume && !hasItem(player)) {
                return new Result(scans, placements, true);
            }
            IBlockState before = level.getBlockState(pos);
            if (!level.setBlockState(pos, state, UPDATE_ALL)) {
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

    boolean done() {
        return scanned >= area.volume();
    }

    long scanned() {
        return scanned;
    }

    long volume() {
        return area.volume();
    }

    int placed() {
        return placed;
    }

    String itemName() {
        return new ItemStack(item).getDisplayName();
    }

    String itemId() {
        // 1.8.9 没有 ForgeRegistries，物品注册表保留在 Item.itemRegistry 上。
        return Item.itemRegistry.getNameForObject(item).toString();
    }

    void report(EntityPlayerMP player) {
        LightingTaskManager.sendSystemMessage(player, new ChatComponentTranslation(
                "message.autotorch.slime_summary", placed, itemName(), skippedUnloaded, blocked));
    }

    private boolean hasItem(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            if (stack != null && stack.getItem() == item) {
                return true;
            }
        }
        return false;
    }

    private void consumeItem(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            // 1.8.9 的空槽位是 null，不能直接调用 getItem。
            if (stack != null && stack.getItem() == item) {
                stack.stackSize--;
                if (stack.stackSize <= 0) {
                    player.inventory.setInventorySlotContents(slot, null);
                }
                player.inventory.markDirty();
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

        int scanned() {
            return scanned;
        }

        int placed() {
            return placed;
        }

        boolean outOfItems() {
            return outOfItems;
        }
    }
}
