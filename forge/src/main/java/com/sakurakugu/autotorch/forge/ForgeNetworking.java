package com.sakurakugu.autotorch.forge;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.network.*;
import com.sakurakugu.autotorch.server.ServerConfigNetwork;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.ServerConfigScreen;
import com.sakurakugu.autotorch.network.AutoTorchPayload;
import com.sakurakugu.autotorch.network.CancelLightingPayload;
import com.sakurakugu.autotorch.network.SetSelectionToolPayload;
import com.sakurakugu.autotorch.network.StartLightingPayload;
import com.sakurakugu.autotorch.network.ServerConfigPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import com.sakurakugu.autotorch.network.TaskStatusRequestPayload;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.ServerConfigState;
import com.sakurakugu.autotorch.server.LightingTaskManager;
import com.sakurakugu.autotorch.server.SelectionToolEvents;
import com.sakurakugu.autotorch.server.TaskExportNetwork;
import com.sakurakugu.autotorch.client.TaskExportClient;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.NetworkEvent;
import net.minecraftforge.fml.network.simple.SimpleChannel;


final class ForgeNetworking {
    private static final String PROTOCOL_VERSION = "12";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(AutoTorch.MOD_ID + ":main"),
            () -> PROTOCOL_VERSION,
            ForgeNetworking::acceptsRemoteVersion,
            ForgeNetworking::acceptsRemoteVersion
    );

    /** 接受同协议版本、对方未装模组或原版连接，避免服务端未装时被握手拒绝。 */
    private static boolean acceptsRemoteVersion(String version) {
        return PROTOCOL_VERSION.equals(version) || NetworkRegistry.ABSENT.equals(version)
                || NetworkRegistry.ACCEPTVANILLA.equals(version);
    }

    private ForgeNetworking() {
    }

    static void initialize() {
        CHANNEL.registerMessage(0, StartLightingPayload.class,
                StartLightingPayload::write, StartLightingPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) LightingTaskManager.start(context.getSender(), payload);
                    });
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(1, CancelLightingPayload.class,
                CancelLightingPayload::write, CancelLightingPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) LightingTaskManager.cancel(context.getSender());
                    });
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(2, SetSelectionToolPayload.class,
                SetSelectionToolPayload::write, SetSelectionToolPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            SelectionToolEvents.setEnabled(context.getSender(), payload.enabled(), payload.itemId());
                        }
                    });
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(3, ServerConfigPayload.class,
                ServerConfigPayload::write, ServerConfigPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> ServerConfigState.update(payload));
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(4, TaskStatusRequestPayload.class,
                TaskStatusRequestPayload::write, TaskStatusRequestPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        context.enqueueWork(() -> {
                            if (context.getSender() != null) {
                                sendToPlayer(context.getSender(), LightingTaskManager.status(context.getSender()));
                            }
                        });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(5, TaskStatusPayload.class,
                TaskStatusPayload::write, TaskStatusPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> AutoTorchClientCommands.receiveTaskStatus(payload));
                    }
                    context.setPacketHandled(true);
                });
        ServerConfigNetwork.installSender(ForgeNetworking::sendToPlayer);
        CHANNEL.registerMessage(6, OpenServerConfigScreenPayload.class,
                OpenServerConfigScreenPayload::write, OpenServerConfigScreenPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> { AutoTorchClient.requestOpenServerConfigScreen(); });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(7, ServerConfigSetPayload.class,
                ServerConfigSetPayload::write, ServerConfigSetPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        context.enqueueWork(() -> { if (context.getSender() != null) ServerConfigNetwork.handleSet(context.getSender(), payload); });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(8, ServerConfigResetPayload.class,
                ServerConfigResetPayload::write, ServerConfigResetPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        context.enqueueWork(() -> { if (context.getSender() != null) ServerConfigNetwork.handleReset(context.getSender(), payload); });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(9, ServerConfigResultPayload.class,
                ServerConfigResultPayload::write, ServerConfigResultPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> { ServerConfigScreen.receiveResult(payload); });
                    }
                    context.setPacketHandled(true);
                });
        // 10 号消息同步世界种子，供客户端复现史莱姆区块判定。
        CHANNEL.registerMessage(10, WorldSeedPayload.class,
                WorldSeedPayload::write, WorldSeedPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> LightOverlayState.setWorldSeed(payload.seed()));
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(11, TaskHistoryPayload.class,
                TaskHistoryPayload::write, TaskHistoryPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        context.enqueueWork(() -> {
                            if (context.getSender() != null) {
                                LightingTaskManager.history(context.getSender(), payload.export(), payload.undo());
                            }
                        });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(12, TaskExportRequestPayload.class,
                TaskExportRequestPayload::write, TaskExportRequestPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        context.enqueueWork(() -> {
                            if (context.getSender() != null) TaskExportNetwork.download(context.getSender(), payload);
                        });
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(13, TaskExportPayload.class,
                TaskExportPayload::write, TaskExportPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> TaskExportClient.receive(payload));
                    }
                    context.setPacketHandled(true);
                });
        CHANNEL.registerMessage(14, TaskExportChunkPayload.class,
                TaskExportChunkPayload::write, TaskExportChunkPayload::decode, (payload, supplier) -> {
                    NetworkEvent.Context context = supplier.get();
                    if (context.getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                        context.enqueueWork(() -> TaskExportClient.receive(payload));
                    }
                    context.setPacketHandled(true);
                });
        TaskExportNetwork.installSender(ForgeNetworking::sendToPlayer);
    }

    static void sendToServer(AutoTorchPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    static void sendToPlayer(net.minecraft.entity.player.EntityPlayerMP player, AutoTorchPayload payload) {
        CHANNEL.sendTo(payload, player.connection.getNetworkManager(), NetworkDirection.PLAY_TO_CLIENT);
    }
}
