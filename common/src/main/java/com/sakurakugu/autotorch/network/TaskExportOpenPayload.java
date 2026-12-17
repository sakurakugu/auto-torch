package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端收到聊天栏“另存为”命令后，请求客户端打开导出文件保存对话框。 */
public record TaskExportOpenPayload(UUID exportId) implements AutoTorchPayload {
    // 旧版分支仍使用 ResourceLocation 构造器与自定义载荷通道。
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_export_open");

    public static TaskExportOpenPayload decode(FriendlyByteBuf buffer) {
        return new TaskExportOpenPayload(buffer);
    }

    private TaskExportOpenPayload(FriendlyByteBuf buffer) {
        this(buffer.readUUID());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeUUID(exportId);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
