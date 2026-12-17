package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端返回的导出压缩文件分块；failed 表示读取失败。 */
public final class TaskExportChunkPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_chunk");
    public static final int CHUNK_SIZE = 24 * 1024;
    private final UUID exportId;
    private final long offset;
    private final byte[] data;
    private final boolean last;
    private final boolean failed;

    public TaskExportChunkPayload(UUID exportId, long offset, byte[] data, boolean last, boolean failed) {
        this.exportId = exportId;
        this.offset = offset;
        this.data = data;
        this.last = last;
        this.failed = failed;
    }

    public UUID exportId() { return exportId; }
    public long offset() { return offset; }
    public byte[] data() { return data; }
    public boolean last() { return last; }
    public boolean failed() { return failed; }

    public static TaskExportChunkPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportChunkPayload(buffer.readUUID(), buffer.readLong(), buffer.readByteArray(CHUNK_SIZE),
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
    public ResourceLocation id() { return ID; }
}
