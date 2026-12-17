package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端通知客户端导出已生成；单机时附带导出文件的本地路径。 */
public record TaskExportPayload(UUID exportId, String localPath) implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export");

    public static TaskExportPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportPayload(buffer.readUUID(), buffer.readUtf());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
        buffer.writeUtf(localPath);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
