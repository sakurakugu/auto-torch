package com.sakurakugu.autotorch.neoforge;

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
import com.sakurakugu.autotorch.network.TaskExportOpenPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import com.sakurakugu.autotorch.server.TaskExportNetwork;
import com.sakurakugu.autotorch.client.TaskExportClient;
import com.sakurakugu.autotorch.network.TaskStatusRequestPayload;
import com.sakurakugu.autotorch.network.WorldSeedPayload;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.ServerConfigScreen;
import com.sakurakugu.autotorch.client.ServerConfigState;
import com.sakurakugu.autotorch.server.LightingTaskManager;
import com.sakurakugu.autotorch.server.SelectionToolEvents;
import com.sakurakugu.autotorch.server.ServerConfigNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class NeoForgeNetworking {
    private NeoForgeNetworking() {
    }

    static void register(RegisterPayloadHandlersEvent event) {
        TaskExportNetwork.installSender((player, payload) -> player.connection.send(payload));
        PayloadRegistrar registrar = event.registrar("13").optional();
        registrar.playToServer(TaskExportRequestPayload.TYPE, TaskExportRequestPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) TaskExportNetwork.download(player, payload);
        });
        registrar.playToClient(TaskExportPayload.TYPE, TaskExportPayload.STREAM_CODEC, (payload, context) ->
                TaskExportClient.receive(payload));
        registrar.playToClient(TaskExportChunkPayload.TYPE, TaskExportChunkPayload.STREAM_CODEC, (payload, context) ->
                TaskExportClient.receive(payload));
        registrar.playToClient(TaskExportOpenPayload.TYPE, TaskExportOpenPayload.STREAM_CODEC, (payload, context) ->
                TaskExportClient.open(payload.id()));
        registrar.playToServer(TaskHistoryPayload.TYPE, TaskHistoryPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) LightingTaskManager.history(player, payload.export(), payload.undo());
        });
        registrar.playToServer(StartLightingPayload.TYPE, StartLightingPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) LightingTaskManager.start(player, payload);
        });
        registrar.playToServer(CancelLightingPayload.TYPE, CancelLightingPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) LightingTaskManager.cancel(player);
        });
        registrar.playToServer(SetSelectionToolPayload.TYPE, SetSelectionToolPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) SelectionToolEvents.setEnabled(player, payload.enabled(), payload.toolItem());
        });
        registrar.playToServer(ServerConfigSetPayload.TYPE, ServerConfigSetPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) ServerConfigNetwork.handleSet(player, payload);
        });
        registrar.playToServer(ServerConfigResetPayload.TYPE, ServerConfigResetPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) ServerConfigNetwork.handleReset(player, payload);
        });
        registrar.playToServer(TaskStatusRequestPayload.TYPE, TaskStatusRequestPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                player.connection.send(LightingTaskManager.status(player));
            }
        });
        registrar.playToClient(ServerConfigPayload.TYPE, ServerConfigPayload.STREAM_CODEC, (payload, context) ->
                ServerConfigState.update(payload));
        registrar.playToClient(OpenServerConfigScreenPayload.TYPE, OpenServerConfigScreenPayload.STREAM_CODEC,
                (payload, context) -> AutoTorchClient.requestOpenServerConfigScreen());
        registrar.playToClient(ServerConfigResultPayload.TYPE, ServerConfigResultPayload.STREAM_CODEC,
                (payload, context) -> ServerConfigScreen.receiveResult(payload));
        registrar.playToClient(TaskStatusPayload.TYPE, TaskStatusPayload.STREAM_CODEC, (payload, context) ->
                AutoTorchClientCommands.receiveTaskStatus(payload));
        registrar.playToClient(WorldSeedPayload.TYPE, WorldSeedPayload.STREAM_CODEC, (payload, context) ->
                LightOverlayState.setWorldSeed(payload.seed()));
    }
}
