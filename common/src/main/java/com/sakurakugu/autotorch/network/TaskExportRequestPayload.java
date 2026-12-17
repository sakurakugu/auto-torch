package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 客户端按偏移量请求导出文件的下一块内容。 */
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

    public static TaskExportRequestPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportRequestPayload(buffer.readUUID(), buffer.readLong());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(id);
        buffer.writeLong(offset);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
