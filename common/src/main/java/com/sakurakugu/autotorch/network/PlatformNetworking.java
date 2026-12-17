package com.sakurakugu.autotorch.network;

import com.sakurakugu.autotorch.client.ServerConfigState;
import java.util.Objects;
import java.util.function.Consumer;

/** 由当前加载器安装的客户端到服务端网络桥。 */
public final class PlatformNetworking {
    private static Consumer<AutoTorchPayload> sender = payload -> {
        throw new IllegalStateException("Platform networking has not been initialized");
    };

    private PlatformNetworking() {
    }

    public static void installSender(Consumer<AutoTorchPayload> value) {
        sender = Objects.requireNonNull(value);
    }

    public static void sendToServer(AutoTorchPayload payload) {
        // 服务端未确认安装 Auto Torch 前不发服务端载荷，避免原版/缺模组服务器或加载器抛异常。
        if (!ServerConfigState.isServerAvailable()) return;
        sender.accept(payload);
    }
}

