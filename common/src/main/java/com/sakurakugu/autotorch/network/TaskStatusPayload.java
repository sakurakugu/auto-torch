package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.AutoTorch;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** 服务端返回照明与防生成材料各自的放置数量和物品 ID；没有相应阶段时 ID 为空串。 */
public record TaskStatusPayload(boolean running, int percent, int placed, String placementItem,
        int slimePrevented, String slimePreventionItem, int underwaterPlaced, String underwaterItem)
        implements AutoTorchPayload {
    // 该构造器在 1.21 起标记为待删除，但 common 源码还要给 fabric 编译
    // （原版映射没有 fromNamespaceAndPath/parse 等工厂方法），只能保留构造器写法；
    // forge/neoforge 复用同一份源码时会产生 [removal] 告警，这里按最小范围抑制。
    @SuppressWarnings("removal")
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID, "task_status");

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
