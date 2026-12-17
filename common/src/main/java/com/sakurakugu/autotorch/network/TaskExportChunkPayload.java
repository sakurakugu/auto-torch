package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

import java.util.UUID;

/** 导出文件的一个分块；客户端按偏移量顺序拼接后再解压。 */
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
        UUID id = buffer.readUuid();
        long offset = buffer.readLong();
        // 1.8.9 的 PacketBuffer 没有带长度上限的 readByteArray 重载，读取前自行校验。
        int length = buffer.readVarIntFromBuffer();
        if (length < 0 || length > CHUNK_SIZE) {
            throw new DecoderException("ByteArray with size " + length + " is bigger than allowed " + CHUNK_SIZE);
        }
        byte[] data = new byte[length];
        buffer.readBytes(data);
        return new TaskExportChunkPayload(id, offset, data, buffer.readBoolean(), buffer.readBoolean());
    }

    @Override
    public void write(PacketBuffer buffer) {
        buffer.writeUuid(id);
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
