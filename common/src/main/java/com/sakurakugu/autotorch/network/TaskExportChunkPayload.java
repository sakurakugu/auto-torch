package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端分块下发导出文件；offset 为已写入字节数，last 标记最后一块。 */
public record TaskExportChunkPayload(UUID exportId, long offset, byte[] data, boolean last, boolean failed)
        implements AutoTorchPayload {
    public static final int CHUNK_SIZE = 24 * 1024;
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_chunk");

    public static TaskExportChunkPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportChunkPayload(buffer);
    }

    private TaskExportChunkPayload(FriendlyByteBuf buffer) {
        this(buffer.readUUID(), buffer.readLong(), buffer.readByteArray(CHUNK_SIZE),
                buffer.readBoolean(), buffer.readBoolean());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
        buffer.writeLong(offset);
        buffer.writeByteArray(data);
        buffer.writeBoolean(last);
        buffer.writeBoolean(failed);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
