package com.sakurakugu.autotorch.client;

import com.mojang.blaze3d.platform.InputConstants;

import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.SetSelectionToolPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/** 客户端入口，处理快捷键、选区交互以及选区边框的渲染事件。 */
public final class AutoTorchClient {
    static {
        // 旧版客户端入口静态设置 java.awt.headless=true，而 AWT 的 headless 状态会在首次访问时缓存；
        // 在主菜单前关闭 headless，供导出功能的 AWT 原生保存对话框使用。
        System.setProperty("java.awt.headless", "false");
    }
    private static volatile boolean openServerConfigRequested;
    private static boolean openScreenRequested;
    private Level selectionToolSyncedLevel;
    public static final String CATEGORY = "key.category.autotorch.main";
    public static final KeyMapping OPEN_SCREEN = new KeyMapping(
            "key.autotorch.open_screen",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            CATEGORY
    );
    public static final KeyMapping TOGGLE_LIGHT_OVERLAY = new KeyMapping(
            "key.autotorch.toggle_light_overlay",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F7,
            CATEGORY
    );
    public static final KeyMapping TOGGLE_NEARBY_AUTO_TORCH = new KeyMapping(
            "key.autotorch.toggle_nearby_auto_torch",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            CATEGORY
    );
    public void tick(BlockPos lightOverlayCenter) {
        TaskExportClient.tick();
        Minecraft minecraft = Minecraft.getInstance();
        // 处理打开选区面板的请求，避免在 tick 中直接打开 GUI 导致的异常。(仅限 Fabric 端的bug)
        if (openScreenRequested) {
            openScreenRequested = false;
            if (minecraft.player != null && minecraft.screen == null) {
                minecraft.setScreen(new LightingScreen());
            }
        }
        if (openServerConfigRequested) {
            openServerConfigRequested = false;
            if (minecraft.player != null && minecraft.screen == null) minecraft.setScreen(new ServerConfigScreen());
        }

        BlockPos currentPosition = minecraft.player == null
                ? BlockPos.ZERO : minecraft.player.getCommandSenderBlockPosition();
        // 切换世界或退出存档时重置选区，避免把旧维度坐标带入新世界。
        SelectionState.updateLevel(minecraft.level, currentPosition);
        LightOverlayState.tick(minecraft, lightOverlayCenter);
        NearbyAutoTorch.tick(minecraft);
        syncSelectionToolSetting(minecraft);
        while (OPEN_SCREEN.consumeClick()) {
            if (minecraft.player != null && minecraft.screen == null) {
                minecraft.setScreen(new LightingScreen());
            }
        }
        while (TOGGLE_LIGHT_OVERLAY.consumeClick()) {
            if (minecraft.player != null) {
                boolean enabled = LightOverlayState.toggle();
                minecraft.gui.setOverlayMessage(new TranslatableComponent(enabled
                        ? "message.autotorch.light_overlay_on" : "message.autotorch.light_overlay_off"), false);
            }
        }
        while (TOGGLE_NEARBY_AUTO_TORCH.consumeClick()) {
            if (minecraft.player != null) {
                boolean enabled = !ClientConfig.isNearbyAutoTorchEnabled();
                ClientConfig.setNearbyAutoTorchEnabled(enabled);
                minecraft.gui.setOverlayMessage(new TranslatableComponent(enabled
                        ? "message.autotorch.nearby_auto_torch_on" : "message.autotorch.nearby_auto_torch_off"), false);
            }
        }
    }

    public static void requestOpenScreen() {
        openScreenRequested = true;
    }

    public static void requestOpenServerConfigScreen() {
        openServerConfigRequested = true;
    }

    public boolean onLeftClick(Level level, ItemStack stack, BlockPos pos, boolean start) {
        if (!ClientConfig.isWoodenAxeSelectionEnabled()
                || !level.isClientSide
                || stack.getItem() != ClientConfig.selectionToolItem()) {
            return false;
        }
        // 长按破坏方块会连续触发事件，只在 START 阶段记录一次 A 点。
        if (start) {
            SelectionState.setFirst(pos);
            Minecraft.getInstance().gui.setOverlayMessage(
                    new TranslatableComponent(SelectionState.shape() == AreaShape.SPHERE
                                    ? "message.autotorch.selected_center" : "message.autotorch.selected_a",
                            formatPosition(pos)), false
            );
        }
        return true;
    }

    public boolean onRightClick(Level level, InteractionHand hand, ItemStack stack, BlockPos pos) {
        if (!ClientConfig.isWoodenAxeSelectionEnabled()
                || !level.isClientSide
                || hand != InteractionHand.MAIN_HAND
                || stack.getItem() != ClientConfig.selectionToolItem()) {
            return false;
        }
        SelectionState.setSecond(pos);
        if (SelectionState.shape() == AreaShape.SPHERE) {
            AreaZone draft = SelectionState.draft(pos);
            long maxRadiusSquared = (long) AreaZone.MAX_SPHERE_RADIUS * AreaZone.MAX_SPHERE_RADIUS;
            if (draft.radiusSquared() > maxRadiusSquared) {
                Minecraft.getInstance().gui.setOverlayMessage(
                        new TranslatableComponent("message.autotorch.sphere_radius_too_large",
                                AreaZone.MAX_SPHERE_RADIUS).withStyle(ChatFormatting.RED), false
                );
                return true;
            }
        }
        Minecraft.getInstance().gui.setOverlayMessage(
                new TranslatableComponent(SelectionState.shape() == AreaShape.SPHERE
                                ? "message.autotorch.selected_radius" : "message.autotorch.selected_b",
                        formatPosition(pos)), false
        );
        return true;
    }

    private static String formatPosition(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private void syncSelectionToolSetting(Minecraft minecraft) {
        if (minecraft.level == null) {
            selectionToolSyncedLevel = null;
            // 断开连接后必须等新服务端重新同步，不能沿用上一个服务器的可用状态。
            ServerConfigState.resetServerAvailability();
        } else if (ServerConfigState.isServerAvailable() && minecraft.player != null && minecraft.level != selectionToolSyncedLevel) {
            PlatformNetworking.sendToServer(
                    new SetSelectionToolPayload(ClientConfig.isWoodenAxeSelectionEnabled()));
            selectionToolSyncedLevel = minecraft.level;
        }
    }
}

