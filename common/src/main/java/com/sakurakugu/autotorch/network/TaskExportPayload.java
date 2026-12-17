package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端告知客户端导出编号，以及单人游戏时可直接展示的本地文件路径。 */
public final class TaskExportPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export");
    private final UUID id;
    private final String localPath;

    public TaskExportPayload(UUID id, String localPath) {
        this.id = id;
        this.localPath = localPath;
    }

    public UUID exportId() { return id; }
    public String localPath() { return localPath; }

    public static TaskExportPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportPayload(buffer.readUUID(), buffer.readUtf());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(id);
        buffer.writeUtf(localPath);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
