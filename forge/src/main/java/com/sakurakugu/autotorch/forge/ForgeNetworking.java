package com.sakurakugu.autotorch.forge;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.network.AutoTorchPayload;
import com.sakurakugu.autotorch.network.CancelLightingPayload;
import com.sakurakugu.autotorch.network.OpenServerConfigScreenPayload;
import com.sakurakugu.autotorch.network.SetSelectionToolPayload;
import com.sakurakugu.autotorch.network.StartLightingPayload;
import com.sakurakugu.autotorch.network.ServerConfigPayload;
import com.sakurakugu.autotorch.network.ServerConfigResetPayload;
import com.sakurakugu.autotorch.network.ServerConfigResultPayload;
import com.sakurakugu.autotorch.network.ServerConfigSetPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import com.sakurakugu.autotorch.network.TaskHistoryPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportOpenPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import com.sakurakugu.autotorch.network.TaskStatusRequestPayload;
import com.sakurakugu.autotorch.network.WorldSeedPayload;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.ServerConfigScreen;
import com.sakurakugu.autotorch.client.ServerConfigState;
import com.sakurakugu.autotorch.client.TaskExportClient;
import com.sakurakugu.autotorch.server.LightingTaskManager;
import com.sakurakugu.autotorch.server.ServerConfigNetwork;
import com.sakurakugu.autotorch.server.TaskExportNetwork;
import com.sakurakugu.autotorch.server.SelectionToolEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

final class ForgeNetworking {
    private static final String PROTOCOL_VERSION = "13";
    private static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "main"))
            .networkProtocolVersion(() -> PROTOCOL_VERSION)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION::equals))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL_VERSION::equals))
            .simpleChannel();

    private ForgeNetworking() {
    }

    static void initialize() {
        TaskExportNetwork.installSender(ForgeNetworking::sendToPlayer);
        CHANNEL.registerMessage(0, StartLightingPayload.class,
                StartLightingPayload::write, StartLightingPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) LightingTaskManager.start(context.getSender(), payload);
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, CancelLightingPayload.class,
                CancelLightingPayload::write, CancelLightingPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) LightingTaskManager.cancel(context.getSender());
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(2, SetSelectionToolPayload.class,
                SetSelectionToolPayload::write, SetSelectionToolPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            SelectionToolEvents.setEnabled(context.getSender(), payload.enabled(), payload.toolItem());
                        }
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(3, ServerConfigPayload.class,
                ServerConfigPayload::write, ServerConfigPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> ServerConfigState.update(payload));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(4, TaskStatusRequestPayload.class,
                TaskStatusRequestPayload::write, TaskStatusRequestPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            sendToPlayer(context.getSender(), LightingTaskManager.status(context.getSender()));
                        }
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(5, TaskStatusPayload.class,
                TaskStatusPayload::write, TaskStatusPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> AutoTorchClientCommands.receiveTaskStatus(payload));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(6, ServerConfigSetPayload.class,
                ServerConfigSetPayload::write, ServerConfigSetPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) ServerConfigNetwork.handleSet(context.getSender(), payload);
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(7, ServerConfigResetPayload.class,
                ServerConfigResetPayload::write, ServerConfigResetPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) ServerConfigNetwork.handleReset(context.getSender(), payload);
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(8, OpenServerConfigScreenPayload.class,
                OpenServerConfigScreenPayload::write, OpenServerConfigScreenPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(AutoTorchClient::requestOpenServerConfigScreen);
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(9, ServerConfigResultPayload.class,
                ServerConfigResultPayload::write, ServerConfigResultPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> ServerConfigScreen.receiveResult(payload));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(10, WorldSeedPayload.class,
                WorldSeedPayload::write, WorldSeedPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> LightOverlayState.setWorldSeed(payload.seed()));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(11, TaskHistoryPayload.class,
                TaskHistoryPayload::write, TaskHistoryPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) {
                            LightingTaskManager.history(context.getSender(), payload.export(), payload.undo());
                        }
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(12, TaskExportRequestPayload.class,
                TaskExportRequestPayload::write, TaskExportRequestPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> {
                        if (context.getSender() != null) TaskExportNetwork.download(context.getSender(), payload);
                    });
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(13, TaskExportPayload.class,
                TaskExportPayload::write, TaskExportPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> TaskExportClient.receive(payload));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(14, TaskExportChunkPayload.class,
                TaskExportChunkPayload::write, TaskExportChunkPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> TaskExportClient.receive(payload));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(15, TaskExportOpenPayload.class,
                TaskExportOpenPayload::write, TaskExportOpenPayload::decode, (payload, supplier) -> {
                    var context = supplier.get();
                    context.enqueueWork(() -> TaskExportClient.open(payload.exportId()));
                    context.setPacketHandled(true);
                }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    static void sendToServer(AutoTorchPayload payload) {
        CHANNEL.sendToServer(payload);
    }

    static void sendToPlayer(net.minecraft.server.level.ServerPlayer player, AutoTorchPayload payload) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), payload);
    }
}
