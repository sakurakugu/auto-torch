package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 服务端返回照明与防生成材料各自的放置数量和物品 ID；没有相应阶段时 ID 为空串。 */
public record TaskStatusPayload(boolean running, int percent, int placed, String placementItem,
        int slimePrevented, String slimePreventionItem, int underwaterPlaced, String underwaterItem)
        implements CustomPacketPayload {
    public static final Type<TaskStatusPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskStatusPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskStatusPayload::write, TaskStatusPayload::new);

    private TaskStatusPayload(RegistryFriendlyByteBuf buffer) {
        this(buffer.readBoolean(), buffer.readVarInt(), buffer.readVarInt(), buffer.readUtf(256),
                buffer.readVarInt(), buffer.readUtf(256), buffer.readVarInt(), buffer.readUtf(256));
    }
    private void write(RegistryFriendlyByteBuf buffer) {
        buffer.writeBoolean(running);
        buffer.writeVarInt(percent);
        buffer.writeVarInt(placed);
        buffer.writeUtf(placementItem, 256);
        buffer.writeVarInt(slimePrevented);
        buffer.writeUtf(slimePreventionItem, 256);
        buffer.writeVarInt(underwaterPlaced);
        buffer.writeUtf(underwaterItem, 256);
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
