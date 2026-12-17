package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

import java.util.UUID;

/** 通知客户端出现一份新的导出记录；localPath 仅在单人游戏时携带服务端文件路径。 */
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

    public static TaskExportPayload decode(PacketBuffer buffer) {
        // 1.10.2 的 PacketBuffer 还没有 readUniqueId，用两个 long 还原 UUID。
        return new TaskExportPayload(new UUID(buffer.readLong(), buffer.readLong()),
                buffer.readStringFromBuffer(32767));
    }

    @Override
    public void write(PacketBuffer buffer) {
        buffer.writeLong(id.getMostSignificantBits());
        buffer.writeLong(id.getLeastSignificantBits());
        buffer.writeString(localPath);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}