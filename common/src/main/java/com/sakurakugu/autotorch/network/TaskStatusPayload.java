package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** 服务端返回照明与防生成材料各自的放置数量和物品 ID；没有相应阶段时 ID 为空串。 */
public final class TaskStatusPayload implements AutoTorchPayload {
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_status");
    private final boolean running;
    private final int percent;
    private final int placed;
    private final String placementItem;
    private final int slimePrevented;
    private final String slimePreventionItem;
    private final int underwaterPlaced;
    private final String underwaterItem;

    public TaskStatusPayload(boolean running, int percent, int placed, String placementItem,
            int slimePrevented, String slimePreventionItem, int underwaterPlaced, String underwaterItem) {
        this.running = running;
        this.percent = percent;
        this.placed = placed;
        this.placementItem = placementItem;
        this.slimePrevented = slimePrevented;
        this.slimePreventionItem = slimePreventionItem;
        this.underwaterPlaced = underwaterPlaced;
        this.underwaterItem = underwaterItem;
    }

    public boolean running() { return running; }
    public int percent() { return percent; }
    public int placed() { return placed; }
    public String placementItem() { return placementItem; }
    public int slimePrevented() { return slimePrevented; }
    public String slimePreventionItem() { return slimePreventionItem; }
    public int underwaterPlaced() { return underwaterPlaced; }
    public String underwaterItem() { return underwaterItem; }

    public static TaskStatusPayload decode(FriendlyByteBuf buffer) {
        return new TaskStatusPayload(buffer.readBoolean(), buffer.readVarInt(), buffer.readVarInt(),
                buffer.readUtf(256), buffer.readVarInt(), buffer.readUtf(256), buffer.readVarInt(), buffer.readUtf(256));
    }

    @Override
    public void write(FriendlyByteBuf buffer) {
        buffer.writeBoolean(running);
        buffer.writeVarInt(percent);
        buffer.writeVarInt(placed);
        buffer.writeUtf(placementItem, 256);
        buffer.writeVarInt(slimePrevented);
        buffer.writeUtf(slimePreventionItem, 256);
        buffer.writeVarInt(underwaterPlaced);
        buffer.writeUtf(underwaterItem, 256);
    }

    @Override
    public ResourceLocation id() {
        return ID;
    }
}
