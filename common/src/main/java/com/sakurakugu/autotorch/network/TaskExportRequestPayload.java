package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

import java.util.UUID;

/** 客户端请求从 offset 处开始下载导出文件。 */
public final class TaskExportRequestPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_request");
    private final UUID id;
    private final long offset;

    public TaskExportRequestPayload(UUID id, long offset) {
        this.id = id;
        this.offset = offset;
    }

    public UUID exportId() { return id; }
    public long offset() { return offset; }

    public static TaskExportRequestPayload decode(PacketBuffer buffer) {
        return new TaskExportRequestPayload(new UUID(buffer.readLong(), buffer.readLong()), buffer.readLong());
    }

    @Override
    public void write(PacketBuffer buffer) {
        buffer.writeLong(id.getMostSignificantBits());
        buffer.writeLong(id.getLeastSignificantBits());
        buffer.writeLong(offset);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}