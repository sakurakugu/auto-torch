package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record TaskExportPayload(UUID id, String localPath) implements CustomPacketPayload {
    public static final Type<TaskExportPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_export"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskExportPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskExportPayload::write, TaskExportPayload::new);

    private TaskExportPayload(RegistryFriendlyByteBuf buffer) { this(buffer.readUUID(), buffer.readUtf()); }
    private void write(RegistryFriendlyByteBuf buffer) { buffer.writeUUID(id); buffer.writeUtf(localPath); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
