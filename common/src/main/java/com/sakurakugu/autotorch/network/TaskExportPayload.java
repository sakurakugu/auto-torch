package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端告知客户端导出已完成，并提供导出 ID 与单机存档内的路径。 */
public record TaskExportPayload(UUID exportId, String localPath) implements AutoTorchPayload {
    // 旧版分支仍使用 ResourceLocation 构造器与自定义载荷通道。
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export");

    public static TaskExportPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportPayload(buffer);
    }

    private TaskExportPayload(FriendlyByteBuf buffer) {
        this(buffer.readUUID(), buffer.readUtf());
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
