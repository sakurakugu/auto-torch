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
import java.util.UUID;
import java.util.function.BiConsumer;

/** 服务端导出文件的存放位置、通知与分块下载；1.7.10 由旧版 IMessage 适配层转发。 */
public final class TaskExportNetwork {
    private static BiConsumer<EntityPlayerMP, AutoTorchPayload> sender = (player, payload) -> { };

    private TaskExportNetwork() { }

    public static void installSender(BiConsumer<EntityPlayerMP, AutoTorchPayload> value) { sender = value; }

    static Path path(MinecraftServer server, UUID player, UUID id) {
        // 导出文件固定保存在主世界存档目录下的 autotorch/exports。
        return server.worldServerForDimension(0).getSaveHandler().getWorldDirectory().toPath()
                .resolve("autotorch").resolve("exports")
                .resolve(player + "-" + id + ".json.gz");
    }

    static void offer(EntityPlayerMP player, UUID id, Path path) {
        MinecraftServer server = player.mcServer;
        // 旧版没有公开服务器是否已对局域网开放的判断，只按单人存档与房主身份展示本地路径。
        boolean singleplayer = server.isSinglePlayer() && player.getGameProfile().getName().equals(server.getServerOwner());
        sender.accept(player, new TaskExportPayload(id, singleplayer ? path.toAbsolutePath().normalize().toString() : ""));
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
