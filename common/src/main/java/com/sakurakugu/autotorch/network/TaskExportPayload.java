package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 通知客户端导出的结果 ID；单机存档还附带服务端已写出的文件路径。 */
public final class TaskExportPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export");
    private final UUID exportId;
    private final String localPath;

    public TaskExportPayload(UUID exportId, String localPath) {
        this.exportId = exportId;
        this.localPath = localPath;
    }

    public UUID exportId() { return exportId; }
    public String localPath() { return localPath; }

    public static TaskExportPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportPayload(buffer.readUUID(), buffer.readUtf());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
        buffer.writeUtf(localPath);
    }

    @Override
    public ResourceLocation id() { return ID; }
}
