package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.network.AutoTorchPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;

public final class TaskExportNetwork {
    private static BiConsumer<EntityPlayerMP, AutoTorchPayload> sender = (player, payload) -> { };

    private TaskExportNetwork() { }

    public static void installSender(BiConsumer<EntityPlayerMP, AutoTorchPayload> value) { sender = value; }

    static Path path(MinecraftServer server, UUID player, UUID id) {
        return server.worldServerForDimension(0).getSaveHandler().getWorldDirectory().toPath()
                .resolve("autotorch").resolve("exports")
                .resolve(player + "-" + id + ".json.gz");
    }

    static void offer(EntityPlayerMP player, UUID id, Path path) {
        MinecraftServer server = player.mcServer;
        // 与新版一致的判定：单人、未对局域网公开、且是存档所有者才回传本地文件路径。
        // IntegratedServer 是客户端类，专用服务器加载会触发 FML SideTransformer 报错；改为反射判断局域网公开状态。
        boolean singleplayer = server.isSinglePlayer() && !isPublishedIntegratedServer(server)
                && Objects.equals(server.getServerOwner(), player.getName());
        sender.accept(player, new TaskExportPayload(id, singleplayer ? path.toAbsolutePath().normalize().toString() : ""));
    }

    /** 仅 IntegratedServer 提供 getPublic()；专用服务器没有该方法，按未公开处理。 */
    private static boolean isPublishedIntegratedServer(MinecraftServer server) {
        try {
            Object published = server.getClass().getMethod("getPublic").invoke(server);
            return Boolean.TRUE.equals(published);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void download(EntityPlayerMP player, TaskExportRequestPayload request) {
        sender.accept(player, readChunk(path(player.mcServer, player.getUniqueID(), request.exportId()), request));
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