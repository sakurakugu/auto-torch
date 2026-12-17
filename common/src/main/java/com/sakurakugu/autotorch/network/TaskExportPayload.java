package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

import java.util.UUID;

/** 服务端通知客户端导出已完成，并携带单机存档里的导出文件路径。 */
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
        return new TaskExportPayload(TaskPayloadCodec.readUuid(buffer), PacketStrings.read(buffer, 4096));
    }

    @Override
    public void write(PacketBuffer buffer) {
        TaskPayloadCodec.writeUuid(buffer, id);
        PacketStrings.write(buffer, localPath);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
