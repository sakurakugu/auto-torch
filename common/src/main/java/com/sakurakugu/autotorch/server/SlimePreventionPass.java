package com.sakurakugu.autotorch.server;

import java.util.List;

import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.network.AreaZone;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;
import net.minecraftforge.registries.ForgeRegistries;

/** 逐格处理地下史莱姆生成面；不依赖亮度、随机生成概率或玩家距离。 */
final class SlimePreventionPass {
    private static final int UPDATE_ALL = 3;

    private final WorldServer level;
    private final SlimePreventionArea area;
    private final AreaZoneIndex exclusions;
    private final ItemBlock item;
    private final IBlockState state;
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
        this.state = SlimeSpawnRules.preventionState(item);
        this.consume = consume;
        this.history = history;
        this.area = new SlimePreventionArea(selection, minY, maxY,
                (chunkX, chunkZ) -> SlimeSpawnRules.isSlimeChunk(chunkX, chunkZ, level.getSeed()));
    }

    Result tick(EntityPlayerMP player, int scanBudget, int placeBudget) {
        int scans = 0;
        int placements = 0;
        while (!done() && scans < scanBudget && placements < placeBudget) {
            BlockPos pos = area.positionAt(scanned++);
            scans++;
            // 排除区可能位于原选区外、扩展后的区块内，不能预先按原选区裁剪。
            if (exclusions.contains(pos)) continue;
            if (!level.isBlockLoaded(pos)) {
                skippedUnloaded++;
                continue;
            }
            // 只检查方块碰撞，避免暂时路过的生物让生成点被永久漏掉。
            if (!SlimeSpawnRules.isSpawnPositionOk(level, pos)) {
                continue;
            }
            if (level.getBlockState(pos).getMaterial() != Material.AIR
                    || !state.isValidPosition(level, pos)
                    || !SlimeSpawnRules.preventsSpawning(level, pos, state)
                    || !level.isBlockModifiable(player, pos)
                    || !isUnobstructed(pos)) {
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

    ITextComponent itemName() {
        return new ItemStack(item).getDisplayName();
    }

    String itemId() {
        return ForgeRegistries.ITEMS.getKey(item).toString();
    }

    void report(EntityPlayerMP player) {
        player.sendStatusMessage(new TextComponentTranslation("message.autotorch.slime_summary",
                placed, itemName(), skippedUnloaded, blocked), false);
    }

    /** 放置位置本身不能被实体占据；只检查方块体积，避免临时经过的生物造成永久漏铺。 */
    private boolean isUnobstructed(BlockPos pos) {
        List<Entity> entities = level.getEntitiesWithinAABB(Entity.class, new AxisAlignedBB(pos),
                entity -> !(entity instanceof EntityPlayer) || !((EntityPlayer) entity).isSpectator());
        return entities.isEmpty();
    }

    private boolean hasItem(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            if (player.inventory.getStackInSlot(slot).getItem() == item) {
                return true;
            }
        }
        return false;
    }

    private void consumeItem(EntityPlayerMP player) {
        for (int slot = 0; slot < player.inventory.getSizeInventory(); slot++) {
            ItemStack stack = player.inventory.getStackInSlot(slot);
            if (stack.getItem() == item) {
                stack.shrink(1);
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
