package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.network.AutoTorchPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.BiConsumer;

/** 服务端保存导出压缩文件，并按偏移量分块发送给客户端。 */
public final class TaskExportNetwork {
    private static BiConsumer<ServerPlayer, AutoTorchPayload> sender = (player, payload) -> { };

    private TaskExportNetwork() { }

    public static void installSender(BiConsumer<ServerPlayer, AutoTorchPayload> value) { sender = value; }

    static Path path(MinecraftServer server, UUID player, UUID id) {
        // 1.15.2：SaveFormat.getBaseDir() 是客户端专用，改用未标记的 getFile(levelName, path) 定位存档目录。
        return server.getStorageSource().getFile(server.getLevelIdName(), "").toPath()
                .resolve("autotorch/exports")
                .resolve(player + "-" + id + ".json.gz");
    }

    static void offer(ServerPlayer player, UUID id, Path path) {
        MinecraftServer server = player.getLevel().getServer();
        boolean singleplayer = server.isSingleplayer() && !server.isPublished()
                && server.isSingleplayerOwner(player.getGameProfile());
        sender.accept(player, new TaskExportPayload(id, singleplayer ? path.toAbsolutePath().normalize().toString() : ""));
    }

    public static void download(ServerPlayer player, TaskExportRequestPayload request) {
        sender.accept(player, readChunk(path(player.getLevel().getServer(), player.getUUID(), request.exportId()), request));
    }

    static TaskExportChunkPayload readChunk(Path path, TaskExportRequestPayload request) {
        try (FileChannel file = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = file.size();
            if (request.offset() < 0 || request.offset() > size) throw new IOException("Invalid export offset");
            byte[] data = new byte[(int) Math.min(TaskExportChunkPayload.CHUNK_SIZE, size - request.offset())];
            file.position(request.offset());
            ByteBuffer buffer = ByteBuffer.wrap(data);
            while (buffer.hasRemaining() && file.read(buffer) > 0) { }
            return new TaskExportChunkPayload(request.exportId(), request.offset(),
                    Arrays.copyOf(data, buffer.position()), request.offset() + buffer.position() == size, false);
        } catch (IOException exception) {
            return new TaskExportChunkPayload(request.exportId(), request.offset(), new byte[0], true, true);
        }
    }
}
