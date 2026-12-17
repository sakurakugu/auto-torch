package com.sakurakugu.autotorch.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.blaze3d.vertex.PoseStack;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.AutoTorchRenderTypes;
import com.sakurakugu.autotorch.client.ClientConfig;
import com.sakurakugu.autotorch.client.LightOverlayRenderer;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.SelectionRenderer;
import com.sakurakugu.autotorch.client.ServerConfigScreen;
import com.sakurakugu.autotorch.client.ServerConfigState;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import com.sakurakugu.autotorch.network.OpenServerConfigScreenPayload;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.ServerConfigPayload;
import com.sakurakugu.autotorch.network.ServerConfigResultPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportOpenPayload;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.client.TaskExportClient;
import com.sakurakugu.autotorch.network.WorldSeedPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.world.InteractionResult;

public final class AutoTorchFabricClient implements ClientModInitializer {
    private CommandDispatcher<SharedSuggestionProvider> suggestionCommands;

    @Override
    public void onInitializeClient() {
        TomlConfigBackend clientConfig = new TomlConfigBackend(
                FabricLoader.getInstance().getConfigDir().resolve("autotorch-client.toml"),
                ConfigDefinitions.CLIENT);
        ClientConfig.install(clientConfig);
        ClientLifecycleEvents.CLIENT_STOPPING.register(minecraft -> {
            clientConfig.close();
            AutoTorchFabric.closeServerConfig();
        });
        PlatformNetworking.installSender(ClientPlayNetworking::send);
        ClientPlayNetworking.registerGlobalReceiver(TaskExportPayload.TYPE, (payload, context) ->
                TaskExportClient.receive(payload));
        ClientPlayNetworking.registerGlobalReceiver(TaskExportChunkPayload.TYPE, (payload, context) ->
                TaskExportClient.receive(payload));
        ClientPlayNetworking.registerGlobalReceiver(TaskExportOpenPayload.TYPE, (payload, context) ->
                TaskExportClient.open(payload.id()));
        ClientPlayNetworking.registerGlobalReceiver(ServerConfigPayload.TYPE, (payload, context) ->
                ServerConfigState.update(payload));
        ClientPlayNetworking.registerGlobalReceiver(OpenServerConfigScreenPayload.TYPE, (payload, context) ->
                AutoTorchClient.requestOpenServerConfigScreen());
        ClientPlayNetworking.registerGlobalReceiver(ServerConfigResultPayload.TYPE, (payload, context) ->
                ServerConfigScreen.receiveResult(payload));
        ClientPlayNetworking.registerGlobalReceiver(TaskStatusPayload.TYPE, (payload, context) ->
                AutoTorchClientCommands.receiveTaskStatus(payload));
        ClientPlayNetworking.registerGlobalReceiver(WorldSeedPayload.TYPE, (payload, context) ->
                LightOverlayState.setWorldSeed(payload.seed()));

        AutoTorchClient client = new AutoTorchClient();
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.OPEN_SCREEN);
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.TOGGLE_LIGHT_OVERLAY);
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.TOGGLE_NEARBY_AUTO_TORCH);
        ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
            client.tick(minecraft.gameRenderer.getMainCamera().getBlockPosition());
            updateCommandSuggestions(minecraft);
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) ->
                AutoTorchClientCommands.register(dispatcher));

        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (level instanceof ClientLevel clientLevel
                    && client.onLeftClick(clientLevel, player.getItemInHand(hand), pos, true)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level instanceof ClientLevel clientLevel
                    && client.onRightClick(clientLevel, hand, player.getItemInHand(hand), hit.getBlockPos())) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            var camera = context.camera().getPosition();
            SelectionRenderer.extract(context.camera().getBlockPosition());
            LightOverlayRenderer.extract();
            // AFTER_ENTITIES 使用原版矩阵栈；相机视图旋转已经由全局模型视图矩阵应用。
            PoseStack poseStack = context.matrixStack();
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            SelectionRenderer.render(camera, poseStack, buffers);
            LightOverlayRenderer.render(camera, poseStack, buffers);
            // 自定义几何必须在当前相机矩阵仍有效时提交，避免共享缓冲区延迟冲刷。
            LightOverlayRenderer.endBatches(buffers);
            AutoTorchRenderTypes.endBatches(buffers);
            buffers.endBatch(RenderType.lines());
            buffers.endBatch(AutoTorchRenderTypes.seeThroughLines());
            buffers.endBatch(SelectionRenderer.faceRenderType());
        });
    }

    private void updateCommandSuggestions(Minecraft minecraft) {
        if (minecraft.player == null) {
            suggestionCommands = null;
            return;
        }
        // 服务端命令树会与客户端命令树共用补全调度器，连接后合并一次以保留本地子命令补全。
        CommandDispatcher<SharedSuggestionProvider> commands = minecraft.player.connection.getCommands();
        if (commands != suggestionCommands) {
            AutoTorchClientCommands.register(commands);
            suggestionCommands = commands;
        }
    }
}
