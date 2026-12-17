package com.sakurakugu.autotorch.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.SetSelectionToolPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;

/** 客户端入口，处理快捷键、选区交互以及选区边框的渲染事件。 */
public final class AutoTorchClient {
    private static boolean openScreenRequested;
    /** 由网络回调写入、客户端 tick 读取，需要保证可见性。 */
    private static volatile boolean openServerConfigRequested;
    private ClientLevel selectionToolSyncedLevel;
    private boolean selectionToolSyncedEnabled;
    private String selectionToolSyncedItem;
    public static final KeyMapping.Category CATEGORY = new KeyMapping.Category(
            Identifier.fromNamespaceAndPath(AutoTorch.MOD_ID, "main")
    );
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
        ClientConfig.applyPendingReload();
        Minecraft minecraft = Minecraft.getInstance();
        // 处理打开选区面板的请求，避免在 tick 中直接打开 GUI 导致的异常。(仅限 Fabric 端的bug)
        if (openScreenRequested) {
            openScreenRequested = false;
            if (minecraft.player != null && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new LightingScreen());
            }
        }
        // 管理员界面由服务端命令触发；同样延迟到 tick 中打开，避免在网络回调里切换界面。
        if (openServerConfigRequested) {
            openServerConfigRequested = false;
            if (minecraft.player != null && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new ServerConfigScreen());
            }
        }

        BlockPos currentPosition = minecraft.player == null ? BlockPos.ZERO : minecraft.player.blockPosition();
        // 切换世界或退出存档时重置选区，避免把旧维度坐标带入新世界。
        SelectionState.updateLevel(minecraft.level, currentPosition);
        LightOverlayState.tick(minecraft, lightOverlayCenter);
        NearbyAutoTorch.tick(minecraft);
        syncSelectionToolSetting(minecraft);
        while (OPEN_SCREEN.consumeClick()) {
            if (minecraft.player != null && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new LightingScreen());
            }
        }
        while (TOGGLE_LIGHT_OVERLAY.consumeClick()) {
            if (minecraft.player != null) {
                boolean enabled = LightOverlayState.toggle();
                minecraft.gui.hud.setOverlayMessage(Component.translatable(enabled
                        ? "message.autotorch.light_overlay_on" : "message.autotorch.light_overlay_off"), false);
            }
        }
        while (TOGGLE_NEARBY_AUTO_TORCH.consumeClick()) {
            if (minecraft.player != null) {
                boolean enabled = !ClientConfig.isNearbyAutoTorchEnabled();
                ClientConfig.setNearbyAutoTorchEnabled(enabled);
                minecraft.gui.hud.setOverlayMessage(Component.translatable(enabled
                        ? "message.autotorch.nearby_auto_torch_on"
                        : "message.autotorch.nearby_auto_torch_off"), false);
            }
        }
    }

    public static void requestOpenScreen() {
        openScreenRequested = true;
    }

    /** 服务端命令 /autotorch serverconfig gui 请求客户端打开管理员界面。 */
    public static void requestOpenServerConfigScreen() {
        openServerConfigRequested = true;
    }

    public boolean onLeftClick(ClientLevel level, ItemStack stack, BlockPos pos, boolean start) {
        if (!ClientConfig.isSelectionToolEnabled()
                || !level.isClientSide()
                || !stack.is(ClientConfig.selectionToolItem())) {
            return false;
        }
        // 长按破坏方块会连续触发事件，只在 START 阶段记录一次 A 点。
        if (start) {
            SelectionState.setFirst(pos);
            Minecraft.getInstance().gui.hud.setOverlayMessage(
                    Component.translatable(SelectionState.shape() == AreaShape.SPHERE
                                    ? "message.autotorch.selected_center" : "message.autotorch.selected_a",
                            formatPosition(pos)), false
            );
        }
        return true;
    }

    public boolean onRightClick(ClientLevel level, InteractionHand hand, ItemStack stack, BlockPos pos) {
        if (!ClientConfig.isSelectionToolEnabled()
                || !level.isClientSide()
                || hand != InteractionHand.MAIN_HAND
                || !stack.is(ClientConfig.selectionToolItem())) {
            return false;
        }
        SelectionState.setSecond(pos);
        if (SelectionState.shape() == AreaShape.SPHERE) {
            AreaZone draft = SelectionState.draft(pos);
            long maxRadiusSquared = (long) AreaZone.MAX_SPHERE_RADIUS * AreaZone.MAX_SPHERE_RADIUS;
            if (draft.radiusSquared() > maxRadiusSquared) {
                Minecraft.getInstance().gui.hud.setOverlayMessage(
                        Component.translatable("message.autotorch.sphere_radius_too_large",
                                AreaZone.MAX_SPHERE_RADIUS).withStyle(ChatFormatting.RED), false
                );
                return true;
            }
        }
        Minecraft.getInstance().gui.hud.setOverlayMessage(
                Component.translatable(SelectionState.shape() == AreaShape.SPHERE
                                ? "message.autotorch.selected_radius" : "message.autotorch.selected_b",
                        formatPosition(pos)), false
        );
        return true;
    }

    private static String formatPosition(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private void syncSelectionToolSetting(Minecraft minecraft) {
        boolean enabled = ClientConfig.isSelectionToolEnabled();
        String item = ClientConfig.stringValue(ConfigDefinitions.SELECTION_TOOL_ITEM);
        if (minecraft.level == null) {
            LightOverlayState.setWorldSeedUnavailable();
            selectionToolSyncedLevel = null;
            // 断开连接后必须等新服务端重新同步，不能沿用上一个服务器的可用状态。
            ServerConfigState.resetServerAvailability();
        } else if (ServerConfigState.isServerAvailable() && minecraft.player != null && (minecraft.level != selectionToolSyncedLevel
                || enabled != selectionToolSyncedEnabled || !item.equals(selectionToolSyncedItem))) {
            PlatformNetworking.sendToServer(
                    new SetSelectionToolPayload(enabled, item));
            selectionToolSyncedLevel = minecraft.level;
            selectionToolSyncedEnabled = enabled;
            selectionToolSyncedItem = item;
        }
    }
}
