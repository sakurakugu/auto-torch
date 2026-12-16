package com.sakurakugu.autotorch.forge;

import com.sakurakugu.autotorch.client.AutoTorchClient;
import com.sakurakugu.autotorch.client.AutoTorchClientCommands;
import com.sakurakugu.autotorch.client.ClientConfig;
import com.sakurakugu.autotorch.client.LightOverlayRenderer;
import com.sakurakugu.autotorch.client.LightOverlayState;
import com.sakurakugu.autotorch.client.SelectionRenderer;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Forge 1.11.2 客户端入口。
 * 1.11.2 没有客户端配置加载事件，TOML 在 preInit 已同步加载，这里只负责安装配置后端、网络出口、按键与渲染事件。
 */
final class AutoTorchForgeClient {
    private final AutoTorchClient client = new AutoTorchClient();
    private BlockPos selectionClickPos;

    private AutoTorchForgeClient() {
        // 1.11.2 的 TOML 已在 preInit 同步加载，这里直接安装即可发布第一份客户端配置快照。
        ClientConfig.install(ForgeConfigs.CLIENT);
        PlatformNetworking.installSender(ForgeNetworking::sendToServer);
        ClientRegistry.registerKeyBinding(AutoTorchClient.OPEN_SCREEN);
        ClientRegistry.registerKeyBinding(AutoTorchClient.TOGGLE_LIGHT_OVERLAY);
        ClientRegistry.registerKeyBinding(AutoTorchClient.TOGGLE_NEARBY_AUTO_TORCH);
        ClientCommandHandler.instance.registerCommand(new LegacyAutoTorchClientCommand());
        MinecraftForge.EVENT_BUS.register(this);
    }

    static void initialize() { new AutoTorchForgeClient(); }

    @SubscribeEvent public void onChat(ClientChatReceivedEvent event) {
        if (event.getType() != 2 || event.getMessage() == null) return;
        // 1.11.2 的 setOverlayMessage(ITextComponent, boolean) 会先转成无格式文本，进度条颜色会丢；
        // 改用带样式码的文本走 String 重载，显示位置和其他版本一致。
        ITextComponent message = event.getMessage();
        event.setCanceled(true);
        Minecraft.getMinecraft().ingameGUI.setOverlayMessage(message.getFormattedText(), false);
    }

    @SubscribeEvent public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Minecraft minecraft = Minecraft.getMinecraft();
            Entity view = minecraft.getRenderViewEntity();
            client.tick(view == null ? BlockPos.ORIGIN
                    : new BlockPos(ActiveRenderInfo.projectViewFromEntity(view, 1.0F)));
            if (!Minecraft.getMinecraft().gameSettings.keyBindAttack.isKeyDown()) selectionClickPos = null;
        }
    }

    @SubscribeEvent public void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        boolean start = selectionClickPos == null || !selectionClickPos.equals(event.getPos());
        if (event.getEntityPlayer() != null && event.getEntityPlayer().world instanceof WorldClient) {
            LightOverlayState.markBlockDirty((WorldClient) event.getEntityPlayer().world, event.getPos());
            if (client.onLeftClick((WorldClient) event.getEntityPlayer().world, event.getEntityPlayer().getHeldItem(event.getHand()), event.getPos(), start)) {
                selectionClickPos = event.getPos(); event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent public void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntityPlayer() != null && event.getEntityPlayer().world instanceof WorldClient) {
            // Forge 放置方块时不总会及时触发客户端世界的方块 dirty 通知，提前标记以便渲染阶段复核。
            LightOverlayState.markBlockDirty((WorldClient) event.getEntityPlayer().world, event.getPos());
            if (client.onRightClick((WorldClient) event.getEntityPlayer().world, event.getHand(), event.getEntityPlayer().getHeldItem(event.getHand()), event.getPos())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent public void onRender(RenderWorldLastEvent event) {
        Minecraft minecraft = Minecraft.getMinecraft(); if (minecraft.world == null) return;
        Entity view = minecraft.getRenderViewEntity(); if (view == null) return;
        float partial = event.getPartialTicks();
        Vec3d origin = new Vec3d(view.lastTickPosX + (view.posX - view.lastTickPosX) * partial, view.lastTickPosY + (view.posY - view.lastTickPosY) * partial, view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partial);
        Vec3d camera = ActiveRenderInfo.projectViewFromEntity(view, partial);
        BlockPos cameraPos = new BlockPos(camera);
        // Forge 客户端 tick 可能早于原版光照传播，在渲染阶段再次复核已完成的更新。
        LightOverlayState.tick(minecraft, cameraPos);
        BlockPos selectionFallback = minecraft.player == null ? cameraPos : minecraft.player.getPosition();
        SelectionRenderer.extract(selectionFallback); LightOverlayRenderer.extract();
        SelectionRenderer.render(origin); LightOverlayRenderer.render(origin);
    }
}
