package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** 服务端收到聊天栏“另存为”命令后，请求客户端打开导出文件保存对话框。 */
public record TaskExportOpenPayload(UUID id) implements CustomPacketPayload {
    public static final Type<TaskExportOpenPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_export_open"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskExportOpenPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskExportOpenPayload::write, TaskExportOpenPayload::new);

    private TaskExportOpenPayload(RegistryFriendlyByteBuf buffer) { this(buffer.readUUID()); }
    private void write(RegistryFriendlyByteBuf buffer) { buffer.writeUUID(id); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
