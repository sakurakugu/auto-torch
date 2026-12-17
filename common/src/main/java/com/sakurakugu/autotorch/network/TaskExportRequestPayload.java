package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 客户端按偏移量请求导出文件的下一个分块。 */
public final class TaskExportRequestPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_request");
    private final UUID exportId;
    private final long offset;

    public TaskExportRequestPayload(UUID exportId, long offset) {
        this.exportId = exportId;
        this.offset = offset;
    }

    public UUID exportId() { return exportId; }
    public long offset() { return offset; }

    public static TaskExportRequestPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportRequestPayload(buffer.readUUID(), buffer.readLong());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
        buffer.writeLong(offset);
    }

    @Override
    public ResourceLocation id() { return ID; }
}
