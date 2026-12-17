package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** 请求导出、撤回，或先导出再撤回玩家自己的最近一次任务。 */
public record TaskHistoryPayload(boolean export, boolean undo) implements AutoTorchPayload {
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_history");

    public static TaskHistoryPayload decode(FriendlyByteBuf buffer) {
        return new TaskHistoryPayload(buffer);
    }

    private TaskHistoryPayload(FriendlyByteBuf buffer) {
        this(buffer.readBoolean(), buffer.readBoolean());
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeBoolean(export);
        buffer.writeBoolean(undo);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
