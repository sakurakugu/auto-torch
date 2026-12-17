package com.sakurakugu.autotorch.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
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
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.client.TaskExportClient;
import com.sakurakugu.autotorch.network.WorldSeedPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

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
        PlatformNetworking.installSender(payload -> {
            FriendlyByteBuf buffer = PacketByteBufs.create();
            payload.write(buffer);
            ClientPlayNetworking.send(payload.id(), buffer);
        });
        ClientPlayNetworking.registerGlobalReceiver(TaskExportPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    TaskExportPayload payload = TaskExportPayload.decode(buffer);
                    minecraft.execute(() -> TaskExportClient.receive(payload));
                });
        ClientPlayNetworking.registerGlobalReceiver(TaskExportChunkPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    TaskExportChunkPayload payload = TaskExportChunkPayload.decode(buffer);
                    minecraft.execute(() -> TaskExportClient.receive(payload));
                });
        ClientPlayNetworking.registerGlobalReceiver(ServerConfigPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    ServerConfigPayload payload = ServerConfigPayload.decode(buffer);
                    minecraft.execute(() -> ServerConfigState.update(payload));
                });
        ClientPlayNetworking.registerGlobalReceiver(OpenServerConfigScreenPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    OpenServerConfigScreenPayload.decode(buffer);
                    minecraft.execute(AutoTorchClient::requestOpenServerConfigScreen);
                });
        ClientPlayNetworking.registerGlobalReceiver(ServerConfigResultPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    ServerConfigResultPayload payload = ServerConfigResultPayload.decode(buffer);
                    minecraft.execute(() -> ServerConfigScreen.receiveResult(payload));
                });
        ClientPlayNetworking.registerGlobalReceiver(TaskStatusPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    TaskStatusPayload payload = TaskStatusPayload.decode(buffer);
                    minecraft.execute(() -> AutoTorchClientCommands.receiveTaskStatus(payload));
                });
        ClientPlayNetworking.registerGlobalReceiver(WorldSeedPayload.ID,
                (minecraft, handler, buffer, sender) -> {
                    WorldSeedPayload payload = WorldSeedPayload.decode(buffer);
                    minecraft.execute(() -> LightOverlayState.setWorldSeed(payload.seed()));
                });

        AutoTorchClient client = new AutoTorchClient();
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.OPEN_SCREEN);
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.TOGGLE_LIGHT_OVERLAY);
        KeyBindingHelper.registerKeyBinding(AutoTorchClient.TOGGLE_NEARBY_AUTO_TORCH);
        ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
            client.tick(minecraft.gameRenderer.getMainCamera().getBlockPosition());
            updateCommandSuggestions(minecraft);
        });

        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (level.isClientSide) {
                // Fabric 低版本不一定及时触发客户端世界的方块失效通知，提前标记以便下一 tick 复核。
                LightOverlayState.markBlockDirty(level, pos);
            }
            if (client.onLeftClick(level, player.getItemInHand(hand), pos, true)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide) {
                // 方块放置后的光照传播可能晚于交互回调，提前标记放置位置附近的缓存列。
                LightOverlayState.markBlockDirty(level, hit.getBlockPos());
            }
            if (client.onRightClick(level, hand, player.getItemInHand(hand), hit.getBlockPos())) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

    }

    private void updateCommandSuggestions(Minecraft minecraft) {
        if (minecraft.player == null) {
            suggestionCommands = null;
            return;
        }
        // Fabric 1.14.4 没有客户端命令注册 API，直接合并到聊天框使用的命令树以提供本地补全。
        CommandDispatcher<SharedSuggestionProvider> commands = minecraft.player.connection.getCommands();
        if (commands != suggestionCommands) {
            AutoTorchClientCommands.register(commands);
            suggestionCommands = commands;
        }
    }

    public static void renderWorld(Camera camera) {
        Minecraft minecraft = Minecraft.getInstance();
        Vec3 cameraPosition = camera.getPosition();
        SelectionRenderer.extract(camera.getBlockPosition());
        LightOverlayRenderer.extract();
        SelectionRenderer.render(cameraPosition);
        LightOverlayRenderer.render(cameraPosition);
        if (minecraft.level != null && minecraft.level.getFluidState(camera.getBlockPosition()).isEmpty()) {
            LightOverlayRenderer.renderWaterVisible(
                    cameraPosition, target ->
                            minecraft.level.clip(new ClipContext(
                                    cameraPosition, target, ClipContext.Block.COLLIDER,
                                    ClipContext.Fluid.NONE, camera.getEntity()
                            )).getType() == HitResult.Type.MISS);
        }
    }
}
