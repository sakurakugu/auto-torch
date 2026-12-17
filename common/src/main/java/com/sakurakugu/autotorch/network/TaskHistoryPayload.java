package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 请求导出、撤回，或先导出再撤回玩家自己的最近一次任务。 */
public record TaskHistoryPayload(boolean export, boolean undo) implements CustomPacketPayload {
    public static final Type<TaskHistoryPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "task_history"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TaskHistoryPayload> STREAM_CODEC =
            CustomPacketPayload.codec(TaskHistoryPayload::write, TaskHistoryPayload::new);

    private TaskHistoryPayload(RegistryFriendlyByteBuf buffer) { this(buffer.readBoolean(), buffer.readBoolean()); }
    private void write(RegistryFriendlyByteBuf buffer) { buffer.writeBoolean(export); buffer.writeBoolean(undo); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
