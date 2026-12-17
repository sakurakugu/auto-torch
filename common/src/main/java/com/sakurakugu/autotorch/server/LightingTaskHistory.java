package com.sakurakugu.autotorch.server;

import com.google.gson.JsonParser;
import com.sakurakugu.autotorch.TaskExportCompression;
import com.sakurakugu.autotorch.compat.BlockPos;
import com.sakurakugu.autotorch.compat.ItemIds;
import com.sakurakugu.autotorch.compat.WorldAccess;
import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.WorldServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** 任务记录按存档与玩家隔离，撤回复用服务端每刻预算。 */
final class LightingTaskHistory {
    private static final Logger LOGGER = LogManager.getLogger(LightingTaskHistory.class);
    private static final Map<UUID, LightingTaskResult> RESULTS = new HashMap<>();
    private static final Map<UUID, Undo> UNDOS = new HashMap<>();
    private static MinecraftServer currentServer;

    private LightingTaskHistory() { }

    static void bind(MinecraftServer server) {
        if (currentServer == server) return;
        RESULTS.clear();
        UNDOS.clear();
        currentServer = server;
    }

    static boolean undoing(UUID player) { return UNDOS.containsKey(player); }

    static void remember(MinecraftServer server, UUID player, LightingTaskResult result, String status) {
        bind(server);
        result.status = status;
        result.metadata.addProperty("finishedAt", java.time.Instant.now().toString());
        RESULTS.put(player, result);
        save(server, player, result);
    }

    static void action(EntityPlayerMP player, boolean export, boolean undo) {
        MinecraftServer server = player.mcServer;
        bind(server);
        if (LightingTaskManager.status(player).running() || undoing(player.getUniqueID())) {
            message(player, "history_busy");
            return;
        }
        LightingTaskResult result;
        try {
            result = RESULTS.get(player.getUniqueID());
            Path path = historyPath(server, player.getUniqueID());
            if (result == null && Files.exists(path)) {
                // 1.7.10 的 Gson 还没有 JsonParser.parseString 静态方法。
                result = LightingTaskResult.fromJson(new JsonParser().parse(
                        new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject());
                RESULTS.put(player.getUniqueID(), result);
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Failed to read lighting task history", exception);
            message(player, "history_failed");
            return;
        }
        if (result == null) {
            message(player, "history_empty");
            return;
        }
        if (export) {
            UUID exportId = UUID.randomUUID();
            Path path = TaskExportNetwork.path(server, player.getUniqueID(), exportId);
            try {
                writeExport(path, result);
                TaskExportNetwork.offer(player, exportId, path);
            } catch (IOException | RuntimeException exception) {
                LOGGER.error("Failed to export lighting task result", exception);
                message(player, "history_failed");
                return;
            }
        }
        if (!undo) return;
        if (!player.capabilities.allowEdit) {
            message(player, "no_build_permission");
            return;
        }
        if (player.dimension != result.dimension) {
            message(player, "history_dimension");
            return;
        }
        boolean allRestored = true;
        for (LightingTaskResult.Placement placement : result.placements) {
            if (!placement.restored) {
                allRestored = false;
                break;
            }
        }
        if (allRestored) {
            message(player, "history_nothing_to_undo");
            return;
        }
        UNDOS.put(player.getUniqueID(), new Undo(result));
        message(player, "history_undo_started");
    }

    static int tick(MinecraftServer server) {
        bind(server);
        int budget = Math.min(ServerConfig.globalScanBudgetPerTick(), ServerConfig.globalPlaceBudgetPerTick());
        int initialBudget = budget;
        Iterator<Map.Entry<UUID, Undo>> iterator = UNDOS.entrySet().iterator();
        while (iterator.hasNext() && budget > 0) {
            Map.Entry<UUID, Undo> entry = iterator.next();
            EntityPlayerMP player = LightingTaskManager.findPlayer(server, entry.getKey());
            Undo undo = entry.getValue();
            if (player == null || !player.capabilities.allowEdit || player.dimension != undo.result.dimension) {
                if (player != null) message(player, "history_undo_interrupted");
                save(server, entry.getKey(), undo.result);
                iterator.remove();
                continue;
            }
            int limit = Math.min(budget,
                    Math.min(ServerConfig.scanBudgetPerTaskTick(), ServerConfig.placeBudgetPerTaskTick()));
            while (undo.index >= 0 && limit-- > 0) {
                budget--;
                LightingTaskResult.Placement placement = undo.result.placements.get(undo.index--);
                if (placement.restored) continue;
                WorldServer level = player.getServerForPlayer();
                BlockPos pos = placement.pos;
                Block currentBlock = WorldAccess.block(level, pos);
                int currentMeta = level.getBlockMetadata(pos.getX(), pos.getY(), pos.getZ());
                if (!WorldAccess.exists(level, pos)
                        || !level.canMineBlock(player, pos.getX(), pos.getY(), pos.getZ())
                        || !placement.matches(currentBlock, currentMeta)
                        || level.getTileEntity(pos.getX(), pos.getY(), pos.getZ()) != null
                        || !WorldAccess.setBlock(level, pos, placement.before, placement.beforeMeta, 3)) {
                    undo.skipped++;
                    continue;
                }
                placement.restored = true;
                undo.restored++;
                if (placement.consumed) {
                    Item item = ItemIds.resolve(placement.item);
                    if (item == null) {
                        LOGGER.warn("Unknown refund item: {}", placement.item);
                        continue;
                    }
                    ItemStack refund = new ItemStack(item);
                    player.inventory.addItemStackToInventory(refund);
                    if (refund.stackSize > 0) {
                        EntityItem dropped = new EntityItem(level, player.posX, player.posY, player.posZ, refund);
                        // 1.7.10 没有 setDefaultPickupDelay，默认拾取延迟是 10 刻。
                        dropped.delayBeforeCanPickup = 10;
                        level.spawnEntityInWorld(dropped);
                    }
                    player.inventory.markDirty();
                }
            }
            if (undo.index < 0) {
                save(server, entry.getKey(), undo.result);
                message(player, "history_undo_done", undo.restored, undo.skipped);
                iterator.remove();
            }
        }
        return initialBudget - budget;
    }

    static void stop(MinecraftServer server) {
        for (Map.Entry<UUID, Undo> entry : UNDOS.entrySet()) save(server, entry.getKey(), entry.getValue().result);
        UNDOS.clear();
    }

    private static Path root(MinecraftServer server) {
        return server.worldServerForDimension(0).getSaveHandler().getWorldDirectory().toPath().resolve("autotorch");
    }

    private static Path historyPath(MinecraftServer server, UUID player) {
        return root(server).resolve("history").resolve(player + ".json");
    }

    private static void save(MinecraftServer server, UUID player, LightingTaskResult result) {
        try {
            write(historyPath(server, player), result);
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Failed to save lighting task history for {}", player, exception);
            EntityPlayerMP online = LightingTaskManager.findPlayer(server, player);
            if (online != null) message(online, "history_failed");
        }
    }

    private static void write(Path path, LightingTaskResult result) throws IOException {
        writeBytes(path, LightingTaskResult.GSON.toJson(result.toJson()).getBytes(StandardCharsets.UTF_8));
    }

    /** 导出文件使用 GZip 压缩存储，避免历史记录逐条重复占用大量文本空间。 */
    private static void writeExport(Path path, LightingTaskResult result) throws IOException {
        writeBytes(path, TaskExportCompression.compress(
                LightingTaskResult.GSON.toJson(result.toJson()).getBytes(StandardCharsets.UTF_8)));
    }

    private static void writeBytes(Path path, byte[] bytes) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.write(temporary, bytes);
        Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void message(EntityPlayerMP player, String key, Object... arguments) {
        LightingTaskManager.sendSystemMessage(player,
                new ChatComponentTranslation("message.autotorch." + key, arguments));
    }

    private static final class Undo {
        final LightingTaskResult result;
        int index;
        int restored;
        int skipped;

        Undo(LightingTaskResult result) {
            this.result = result;
            index = result.placements.size() - 1;
        }
    }
}
