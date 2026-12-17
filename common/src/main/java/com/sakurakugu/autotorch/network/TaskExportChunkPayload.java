package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

public record TaskExportChunkPayload(UUID id, long offset, byte[] data, boolean last, boolean failed)
        implements CustomPacketPayload {
    public static final int CHUNK_SIZE = 24 * 1024;
    public static final Type<TaskExportChunkPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_export_chunk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskExportChunkPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskExportChunkPayload::write, TaskExportChunkPayload::new);

    private TaskExportChunkPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readUUID(), buffer.readLong(), buffer.readByteArray(CHUNK_SIZE),
                buffer.readBoolean(), buffer.readBoolean());
    }
    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeUUID(id);
        buffer.writeLong(offset);
        buffer.writeByteArray(data);
        buffer.writeBoolean(last);
        buffer.writeBoolean(failed);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
