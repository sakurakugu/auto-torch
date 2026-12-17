package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.compat.BlockPos;
import com.sakurakugu.autotorch.compat.ItemIds;
import com.sakurakugu.autotorch.compat.WorldAccess;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.WorldServer;

/** 逐格处理地下史莱姆生成面；不依赖亮度、随机生成概率或玩家距离。 */
final class SlimePreventionPass {
    private static final int UPDATE_ALL = 3;

    private final WorldServer level;
    private final SlimePreventionArea area;
    private final AreaZoneIndex exclusions;
    private final ItemBlock item;
    private final Block block;
    private final boolean consume;
    private final LightingTaskResult history;
    private long scanned;
    private int placed;
    private int skippedUnloaded;
    private int blocked;

    SlimePreventionPass(WorldServer level, AreaZone selection, int minY, int maxY,
            AreaZoneIndex exclusions, ItemBlock item, boolean consume, LightingTaskResult history) {
        this.level = level;
        this.exclusions = exclusions;
        this.item = item;
        // 1.7.10 没有方块状态，按放置物品对应方块的默认元数据（0）放置。
        this.block = item.field_150939_a;
        this.consume = consume;
        this.history = history;
        area = new SlimePreventionArea(selection, minY, maxY,
                (x, z) -> SlimeSpawnRules.isSlimeChunk(x, z, level.getSeed()));
    }

    Result tick(EntityPlayerMP player, int scanBudget, int placeBudget) {
        int scans = 0;
        int placements = 0;
        while (!done() && scans < scanBudget && placements < placeBudget) {
            BlockPos pos = area.positionAt(scanned++);
            scans++;
            // 排除区可能位于原选区外、扩展后的区块内，不能预先按原选区裁剪。
            if (exclusions.contains(pos)) continue;
            if (!WorldAccess.exists(level, pos)) {
                skippedUnloaded++;
                continue;
            }
            // 只检查方块碰撞，避免暂时路过的生物让生成点被永久漏掉。
            if (!SlimeSpawnRules.isSpawnPositionOk(level, pos)) {
                continue;
            }
            if (!WorldAccess.isAir(level, pos)
                    || !block.canPlaceBlockAt(level, pos.getX(), pos.getY(), pos.getZ())
                    || !block.canBlockStay(level, pos.getX(), pos.getY(), pos.getZ())
                    || !SlimeSpawnRules.preventsSpawning(block)
                    || !level.canMineBlock(player, pos.getX(), pos.getY(), pos.getZ())
                    || !isUnobstructed(pos)) {
                blocked++;
                continue;
            }
            if (consume && !hasItem(player)) {
                return new Result(scans, placements, true);
            }
            int metadata = SlimeSpawnRules.preventionMetadata();
            Block beforeBlock = WorldAccess.block(level, pos);
            int beforeMeta = level.getBlockMetadata(pos.getX(), pos.getY(), pos.getZ());
            if (!WorldAccess.setBlock(level, pos, block, metadata, UPDATE_ALL)) {
                blocked++;
                continue;
            }
            // 以放置后的实际元数据记录 after 状态，避免方块自身修正元数据导致撤回落空。
            int afterMeta = level.getBlockMetadata(pos.getX(), pos.getY(), pos.getZ());
            history.record(pos, beforeBlock, beforeMeta, block, afterMeta, item, consume, "slime_prevention");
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

    /** 1.7.10 的方块名组件用未本地化名的 .name 键，由客户端按本地语言翻译。 */
    IChatComponent itemName() { return new ChatComponentTranslation(item.getUnlocalizedName() + ".name"); }

    String itemId() { return ItemIds.idOf(item); }

    void report(EntityPlayerMP player) {
        LightingTaskManager.sendSystemMessage(player, new ChatComponentTranslation(
                "message.autotorch.slime_summary", placed, itemName(), skippedUnloaded, blocked));
    }

    private boolean isUnobstructed(BlockPos pos) {
        AxisAlignedBB bounds = AxisAlignedBB.getBoundingBox(
                pos.getX(), pos.getY(), pos.getZ(),
                pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1);
        return level.getEntitiesWithinAABB(Entity.class, bounds).isEmpty();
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
            // 1.7.10 的空槽位是 null，不能用它直接调用 getItem。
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

        int scanned() { return scanned; }
        int placed() { return placed; }
        boolean outOfItems() { return outOfItems; }
    }
}
