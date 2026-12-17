package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 客户端按导出 ID 与偏移量请求下一块导出文件。 */
public record TaskExportRequestPayload(UUID exportId, long offset) implements AutoTorchPayload {
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_request");

    public static TaskExportRequestPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportRequestPayload(buffer);
    }

    private TaskExportRequestPayload(FriendlyByteBuf buffer) {
        this(buffer.readUUID(), buffer.readLong());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
        buffer.writeLong(offset);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
