package com.sakurakugu.autotorch.forge;

import com.mojang.brigadier.CommandDispatcher;
import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.ClientConfig;
import com.sakurakugu.autotorch.client.LightOverlayRenderer;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.SelectionRenderer;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.command.ISuggestionProvider;
import net.minecraft.util.ActionResultType;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceContext;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

final class AutoTorchForgeClient {
    private final AutoTorchClient client = new AutoTorchClient();
    private CommandDispatcher<ISuggestionProvider> suggestionCommands;
    private BlockPos selectionClickPos;

    private AutoTorchForgeClient(FMLJavaModLoadingContext context) {
        // Forge 配置在注册后才加载，首次快照要用加载事件刷新，否则会一直读到默认值。
        ClientConfig.installDeferred(ForgeConfigs.CLIENT);
        PlatformNetworking.installSender(ForgeNetworking::sendToServer);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ForgeConfigs.CLIENT.spec());

        context.getModEventBus().addListener(this::onConfigLoading);
        context.getModEventBus().addListener(this::onConfigReloading);
        context.getModEventBus().addListener(this::registerKeys);
        MinecraftForge.EVENT_BUS.addListener(this::onClientChat);
        MinecraftForge.EVENT_BUS.addListener(this::onRender);
        MinecraftForge.EVENT_BUS.addListener(this::onTick);
        MinecraftForge.EVENT_BUS.addListener(this::onLeftClick);
        MinecraftForge.EVENT_BUS.addListener(this::onRightClick);
    }

    static void initialize(FMLJavaModLoadingContext context) {
        new AutoTorchForgeClient(context);
    }

    private void onConfigLoading(ModConfig.Loading event) { updateConfig(event.getConfig()); }
    private void onConfigReloading(ModConfig.ConfigReloading event) { updateConfig(event.getConfig()); }
    private void updateConfig(ModConfig config) {
        if (config.getSpec() == ForgeConfigs.CLIENT.spec()) {
            ClientConfig.reload();
        }
    }

    private void registerKeys(FMLClientSetupEvent event) {
        ClientRegistry.registerKeyBinding(AutoTorchClient.OPEN_SCREEN);
        ClientRegistry.registerKeyBinding(AutoTorchClient.TOGGLE_LIGHT_OVERLAY);
        ClientRegistry.registerKeyBinding(AutoTorchClient.TOGGLE_NEARBY_AUTO_TORCH);
    }

    private void onClientChat(ClientChatEvent event) {
        event.setCanceled(AutoTorchClientCommands.tryExecute(event.getMessage()));
    }

    private void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Minecraft minecraft = Minecraft.getInstance();
            client.tick(minecraft.gameRenderer.getMainCamera().getBlockPosition());
            updateCommandSuggestions();
            if (!Minecraft.getInstance().options.keyAttack.isDown()) {
                selectionClickPos = null;
            }
        }
    }

    private void updateCommandSuggestions() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            suggestionCommands = null;
            return;
        }
        // Forge 1.14.4 没有客户端命令注册事件，直接合并到聊天框使用的命令树以提供本地补全。
        CommandDispatcher<ISuggestionProvider> commands = minecraft.player.connection.getCommands();
        if (commands != suggestionCommands) {
            AutoTorchClientCommands.register(commands);
            suggestionCommands = commands;
        }
    }

    private void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        boolean start = selectionClickPos == null || !selectionClickPos.equals(event.getPos());
        if (event.getEntity().level instanceof ClientWorld) {
            ClientWorld clientWorld = (ClientWorld) event.getEntity().level;
            LightOverlayState.markBlockDirty(clientWorld, event.getPos());
            if (client.onLeftClick(clientWorld, event.getItemStack(), event.getPos(), start)) {
                // 1.18.2 及其以下的事件没有 START 阶段，取消破坏后还会在长按期间重复触发。
                selectionClickPos = event.getPos().immutable();
                event.setCanceled(true);
            }
        }
    }

    private void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity().level instanceof ClientWorld) {
            ClientWorld clientWorld = (ClientWorld) event.getEntity().level;
            // Forge 放置方块时不总会及时触发客户端世界的方块 dirty 通知，提前标记以便渲染阶段复核。
            LightOverlayState.markBlockDirty(clientWorld, event.getPos());
            if (client.onRightClick(clientWorld, event.getHand(), event.getItemStack(), event.getPos())) {
                event.setCancellationResult(ActionResultType.SUCCESS);
                event.setCanceled(true);
            }
        }
    }

    private void onRender(RenderWorldLastEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return;
        ActiveRenderInfo levelCamera = minecraft.gameRenderer.getMainCamera();
        Vec3d camera = levelCamera.getPosition();
        SelectionRenderer.extract(levelCamera.getBlockPosition());
        LightOverlayRenderer.extract();

        SelectionRenderer.render(camera);
        LightOverlayRenderer.render(camera);
        if (minecraft.level.getFluidState(levelCamera.getBlockPosition()).isEmpty()) {
            LightOverlayRenderer.renderWaterVisible(
                    camera, target ->
                            minecraft.level.clip(new RayTraceContext(
                                    camera, target, RayTraceContext.BlockMode.COLLIDER,
                                    RayTraceContext.FluidMode.NONE, levelCamera.getEntity()
                            )).getType() == RayTraceResult.Type.MISS);
        }
    }
}
