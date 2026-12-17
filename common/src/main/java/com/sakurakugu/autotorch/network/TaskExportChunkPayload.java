package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

import java.util.UUID;

/** 服务端分块下发导出文件；每块最大 24 KiB，offset 用于校验顺序。 */
public final class TaskExportChunkPayload implements AutoTorchPayload {
    public static final int CHUNK_SIZE = 24 * 1024;
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_chunk");
    private final UUID id;
    private final long offset;
    private final byte[] data;
    private final boolean last;
    private final boolean failed;

    public TaskExportChunkPayload(UUID id, long offset, byte[] data, boolean last, boolean failed) {
        this.id = id;
        this.offset = offset;
        this.data = data;
        this.last = last;
        this.failed = failed;
    }

    public UUID exportId() { return id; }
    public long offset() { return offset; }
    public byte[] data() { return data; }
    public boolean last() { return last; }
    public boolean failed() { return failed; }

    public static TaskExportChunkPayload decode(PacketBuffer buffer) {
        // readByteArray 会在长度超过 CHUNK_SIZE 时抛出 DecoderException，与新版解码器的限制一致。
        return new TaskExportChunkPayload(new UUID(buffer.readLong(), buffer.readLong()), buffer.readLong(),
                buffer.readByteArray(CHUNK_SIZE), buffer.readBoolean(), buffer.readBoolean());
    }

    @Override
    public void write(PacketBuffer buffer) {
        buffer.writeLong(id.getMostSignificantBits());
        buffer.writeLong(id.getLeastSignificantBits());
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