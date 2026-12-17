package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record TaskExportRequestPayload(UUID id, long offset) implements CustomPacketPayload {
    public static final Type<TaskExportRequestPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_export_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskExportRequestPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskExportRequestPayload::write, TaskExportRequestPayload::new);

    private TaskExportRequestPayload(RegistryFriendlyByteBuf buffer) { this(buffer.readUUID(), buffer.readLong()); }
    private void write(RegistryFriendlyByteBuf buffer) { buffer.writeUUID(id); buffer.writeLong(offset); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
