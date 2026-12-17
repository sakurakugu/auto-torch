package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.network.AutoTorchPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.WorldServer;
import net.minecraft.world.dimension.DimensionType;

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
        WorldServer overworld = server.getWorld(DimensionType.OVERWORLD);
        if (overworld == null) throw new IllegalStateException("Overworld level is not loaded");
        return overworld.getSaveHandler().getWorldDirectory().toPath().resolve("autotorch/exports")
                .resolve(player + "-" + id + ".json.gz");
    }

    static void offer(EntityPlayerMP player, UUID id, Path path) {
        MinecraftServer server = player.getServerWorld().getServer();
        boolean singleplayer = server.isSinglePlayer() && !server.getPublic()
                && Objects.equals(server.getServerOwner(), player.getGameProfile().getName());
        sender.accept(player, new TaskExportPayload(id, singleplayer ? path.toAbsolutePath().normalize().toString() : ""));
    }

    public static void download(EntityPlayerMP player, TaskExportRequestPayload request) {
        sender.accept(player, readChunk(path(player.getServerWorld().getServer(), player.getUniqueID(), request.exportId()), request));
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
