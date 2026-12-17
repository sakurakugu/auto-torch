package com.sakurakugu.autotorch.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sakurakugu.autotorch.TaskExportCompression;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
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
    private static final int UPDATE_ALL = 3;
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
                String json = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
                result = LightingTaskResult.fromJson(
                        new JsonParser().parse(json).getAsJsonObject());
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
        if (!player.isAllowEdit()) {
            LightingTaskManager.sendSystemMessage(player,
                    new TextComponentTranslation("message.autotorch.no_build_permission"), false);
            return;
        }
        if (!LightingTaskResult.dimensionId(player.getServerWorld()).equals(result.dimension)) {
            message(player, "history_dimension");
            return;
        }
        if (result.placements.stream().allMatch(placement -> placement.restored)) {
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
            EntityPlayerMP player = server.getPlayerList().getPlayerByUUID(entry.getKey());
            Undo undo = entry.getValue();
            if (player == null || !player.isAllowEdit()
                    || !LightingTaskResult.dimensionId(player.getServerWorld()).equals(undo.result.dimension)) {
                if (player != null) message(player, "history_undo_interrupted");
                save(server, entry.getKey(), undo.result);
                iterator.remove();
                continue;
            }
            int limit = Math.min(budget,
                    Math.min(ServerConfig.scanBudgetPerTaskTick(), ServerConfig.placeBudgetPerTaskTick()));
            WorldServer level = player.getServerWorld();
            while (undo.index >= 0 && limit-- > 0) {
                budget--;
                LightingTaskResult.Placement placement = undo.result.placements.get(undo.index--);
                if (placement.restored) continue;
                if (!level.isBlockLoaded(placement.pos)
                        || !level.isBlockModifiable(player, placement.pos)
                        || !placement.matches(level.getBlockState(placement.pos))
                        || level.getTileEntity(placement.pos) != null
                        || !level.setBlockState(placement.pos, placement.before, UPDATE_ALL)) {
                    undo.skipped++;
                    continue;
                }
                placement.restored = true;
                undo.restored++;
                if (placement.consumed) {
                    Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(placement.item));
                    if (item != null) {
                        ItemStack refund = new ItemStack(item);
                        if (!player.inventory.addItemStackToInventory(refund) && refund.stackSize > 0) {
                            EntityItem dropped = new EntityItem(level,
                                    player.posX, player.posY, player.posZ, refund);
                            dropped.setDefaultPickupDelay();
                            level.spawnEntityInWorld(dropped);
                        }
                        player.inventory.markDirty();
                    }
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
        for (Map.Entry<UUID, Undo> entry : UNDOS.entrySet()) {
            save(server, entry.getKey(), entry.getValue().result);
        }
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
            EntityPlayerMP online = server.getPlayerList().getPlayerByUUID(player);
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
        ITextComponent message = new TextComponentTranslation("message.autotorch." + key, arguments);
        LightingTaskManager.sendSystemMessage(player, message, false);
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