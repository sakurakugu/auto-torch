package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** 请求导出、撤回，或先导出再撤回玩家自己的最近一次任务。 */
public final class TaskHistoryPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_history");
    private final boolean export;
    private final boolean undo;

    public TaskHistoryPayload(boolean export, boolean undo) {
        this.export = export;
        this.undo = undo;
    }

    public boolean export() { return export; }
    public boolean undo() { return undo; }

    public static TaskHistoryPayload decode(FriendlyByteBuf buffer) {
        return new TaskHistoryPayload(buffer.readBoolean(), buffer.readBoolean());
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
