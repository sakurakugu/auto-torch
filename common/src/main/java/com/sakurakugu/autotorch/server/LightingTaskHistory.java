package com.sakurakugu.autotorch.server;

import com.google.gson.JsonParser;
import com.sakurakugu.autotorch.TaskExportCompression;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelStorage;
import java.util.logging.Level;
import java.util.logging.Logger;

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
    private static final Logger LOGGER = Logger.getLogger(LightingTaskHistory.class.getName());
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

    static void action(ServerPlayer player, boolean export, boolean undo) {
        MinecraftServer server = player.getLevel().getServer();
        bind(server);
        if (LightingTaskManager.status(player).running() || undoing(player.getUUID())) {
            message(player, "history_busy");
            return;
        }
        LightingTaskResult result;
        try {
            result = RESULTS.get(player.getUUID());
            Path path = historyPath(server, player.getUUID());
            if (result == null && Files.exists(path)) {
                result = LightingTaskResult.fromJson(new JsonParser().parse(readText(path)).getAsJsonObject());
                RESULTS.put(player.getUUID(), result);
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Failed to read lighting task history", exception);
            message(player, "history_failed");
            return;
        }
        if (result == null) {
            message(player, "history_empty");
            return;
        }
        if (export) {
            UUID exportId = UUID.randomUUID();
            Path path = TaskExportNetwork.path(server, player.getUUID(), exportId);
            try {
                writeExport(path, result);
                TaskExportNetwork.offer(player, exportId, path);
            } catch (IOException | RuntimeException exception) {
                LOGGER.log(Level.SEVERE, "Failed to export lighting task result", exception);
                message(player, "history_failed");
                return;
            }
        }
        if (!undo) return;
        if (!player.mayBuild()) {
            message(player, "no_build_permission");
            return;
        }
        if (!dimensionId(player.getLevel()).equals(result.dimension)) {
            message(player, "history_dimension");
            return;
        }
        boolean allRestored = true;
        for (LightingTaskResult.Placement placement : result.placements) {
            if (!placement.restored) { allRestored = false; break; }
        }
        if (allRestored) {
            message(player, "history_nothing_to_undo");
            return;
        }
        UNDOS.put(player.getUUID(), new Undo(result));
        message(player, "history_undo_started");
    }

    static int tick(MinecraftServer server) {
        bind(server);
        int budget = Math.min(ServerConfig.globalScanBudgetPerTick(), ServerConfig.globalPlaceBudgetPerTick());
        int initialBudget = budget;
        Iterator<Map.Entry<UUID, Undo>> iterator = UNDOS.entrySet().iterator();
        while (iterator.hasNext() && budget > 0) {
            Map.Entry<UUID, Undo> entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Undo undo = entry.getValue();
            if (player == null || !player.mayBuild()
                    || !dimensionId(player.getLevel()).equals(undo.result.dimension)) {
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
                ServerLevel level = player.getLevel();
                if (!level.hasChunk(SectionPos.blockToSectionCoord(placement.pos.getX()),
                        SectionPos.blockToSectionCoord(placement.pos.getZ()))
                        || !level.mayInteract(player, placement.pos)
                        || !placement.matches(level.getBlockState(placement.pos))
                        || level.getBlockEntity(placement.pos) != null
                        || !level.setBlock(placement.pos, placement.before, 3)) {
                    undo.skipped++;
                    continue;
                }
                placement.restored = true;
                undo.restored++;
                if (placement.consumed) {
                    Item item = Registry.ITEM.getOptional(new ResourceLocation(placement.item)).orElse(null);
                    if (item != null) {
                        ItemStack refund = new ItemStack(item);
                        player.inventory.add(refund);
                        if (!refund.isEmpty()) {
                            net.minecraft.world.phys.Vec3 position = player.position();
                            net.minecraft.world.entity.item.ItemEntity dropped =
                                    new net.minecraft.world.entity.item.ItemEntity(level,
                                            position.x, position.y, position.z, refund);
                            dropped.setDefaultPickUpDelay();
                            level.addFreshEntity(dropped);
                        }
                        player.inventory.setChanged();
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
        ServerLevel overworld = server.getLevel(DimensionType.OVERWORLD);
        if (overworld == null) throw new IllegalStateException("Overworld level is not loaded");
        LevelStorage storage = overworld.getLevelStorage();
        return storage.getFolder().toPath().resolve("autotorch");
    }

    private static Path historyPath(MinecraftServer server, UUID player) {
        return root(server).resolve("history").resolve(player + ".json");
    }

    private static void save(MinecraftServer server, UUID player, LightingTaskResult result) {
        try {
            write(historyPath(server, player), result);
        } catch (IOException | RuntimeException exception) {
            LOGGER.log(Level.SEVERE, "Failed to save lighting task history for " + player, exception);
            ServerPlayer online = server.getPlayerList().getPlayer(player);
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

    private static String readText(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String dimensionId(ServerLevel level) {
        return DimensionType.getName(level.getDimension().getType()).toString();
    }

    private static void message(ServerPlayer player, String key, Object... arguments) {
        player.displayClientMessage(new TranslatableComponent("message.autotorch." + key, arguments), false);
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
