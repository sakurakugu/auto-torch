package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 客户端请求某个导出文件从指定偏移开始的下一个分块。 */
public record TaskExportRequestPayload(UUID exportId, long offset) implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_request");

    public static TaskExportRequestPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportRequestPayload(buffer.readUUID(), buffer.readLong());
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
