package com.sakurakugu.autotorch.client;

import com.sakurakugu.autotorch.TaskExportCompression;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IChatComponent;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** 客户端处理导出通知、另存为对话框以及分块下载后的解压。 */
public final class TaskExportClient {
    private static final Set<UUID> OFFERS = new LinkedHashSet<>();
    private static Object connection;
    private static boolean choosing;
    private static Download download;

    private TaskExportClient() { }

    public static void tick() {
        Object current = Minecraft.getMinecraft().getNetHandler();
        if (connection != current) {
            connection = current;
            OFFERS.clear();
            discard();
        }
        if (download != null && System.nanoTime() - download.lastPacket > 30_000_000_000L) {
            discard();
            message("history_download_failed");
        }
    }

    public static void receive(TaskExportPayload payload) {
        tick();
        OFFERS.add(payload.exportId());
        if (OFFERS.size() > 64) OFFERS.remove(OFFERS.iterator().next());
        IChatComponent text = new ChatComponentTranslation("message.autotorch.history_exported");
        if (Minecraft.getMinecraft().isIntegratedServerRunning() && !payload.localPath().isEmpty()) {
            text.appendSibling(new ChatComponentText(" ")).appendSibling(copyPath(payload.localPath()));
        }
        text.appendSibling(new ChatComponentText(" ")).appendSibling(
                new ChatComponentTranslation("message.autotorch.history_save_as").setChatStyle(new ChatStyle()
                        .setColor(EnumChatFormatting.GREEN).setUnderlined(Boolean.TRUE)
                        .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/autotorch task save " + payload.exportId()))));
        chat(text);
    }

    static IChatComponent copyPath(final String path) {
        // 1.8.9 没有 COPY_TO_CLIPBOARD 点击事件，改为执行本地隐藏命令把路径写入剪贴板。
        return new ChatComponentText(path).setChatStyle(new ChatStyle().setColor(EnumChatFormatting.AQUA)
                .setUnderlined(Boolean.TRUE)
                .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/autotorch task copypath " + path))
                .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentTranslation("message.autotorch.history_copy_path"))));
    }

    public static int save(String value) {
        tick();
        UUID id;
        try { id = UUID.fromString(value); }
        catch (IllegalArgumentException exception) { return 0; }
        if (!OFFERS.contains(id)) {
            message("history_download_expired");
            return 0;
        }
        if (choosing || download != null) {
            message("history_download_busy");
            return 0;
        }
        choosing = true;
        Minecraft minecraft = Minecraft.getMinecraft();
        String destination = null;
        // 该版本还没有 SDL/tinyfd 绑定，改用 JDK 自带的 AWT 文件保存对话框。
        try {
            FileDialog dialog = new FileDialog((Frame) null,
                    LegacyText.string(new ChatComponentTranslation("screen.autotorch.export_task")), FileDialog.SAVE);
            dialog.setDirectory(minecraft.mcDataDir.getAbsolutePath());
            dialog.setFile("autotorch-" + id + ".json");
            dialog.setVisible(true);
            String file = dialog.getFile();
            if (file != null) destination = new File(dialog.getDirectory(), file).getAbsolutePath();
            dialog.dispose();
        } catch (RuntimeException | LinkageError exception) {
            choosing = false;
            message("history_download_failed");
            return 1;
        }
        choosing = false;
        if (destination == null || destination.isEmpty()) return 1;
        try {
            Path target = Paths.get(destination).toAbsolutePath();
            Path temporary = Files.createTempFile(target.getParent(), ".autotorch-", ".tmp");
            download = new Download(id, target, temporary);
            PlatformNetworking.sendToServer(new TaskExportRequestPayload(id, 0));
        } catch (IOException | RuntimeException exception) {
            discard();
            message("history_download_failed");
        }
        return 1;
    }

    public static void receive(TaskExportChunkPayload payload) {
        tick();
        if (download == null || !download.id.equals(payload.exportId()) || download.offset != payload.offset()) return;
        try {
            if (payload.failed() || (!payload.last() && payload.data().length == 0)) {
                throw new IOException("Export download failed");
            }
            Files.write(download.temporary, payload.data(), StandardOpenOption.APPEND);
            download.offset += payload.data().length;
            download.lastPacket = System.nanoTime();
            if (payload.last()) {
                // 服务端保存的是 GZip 压缩的 JSON，下载完成后在这里自动解压成明文再写入目标文件。
                TaskExportCompression.decompress(download.temporary, download.target);
                Files.deleteIfExists(download.temporary);
                chat(new ChatComponentTranslation("message.autotorch.history_saved",
                        copyPath(download.target.toString())));
                download = null;
            } else {
                PlatformNetworking.sendToServer(new TaskExportRequestPayload(download.id, download.offset));
            }
        } catch (IOException | RuntimeException exception) {
            discard();
            message("history_download_failed");
        }
    }

    private static void discard() {
        if (download == null) return;
        try { Files.deleteIfExists(download.temporary); }
        catch (IOException exception) { }
        download = null;
    }

    private static void message(String key) {
        chat(new ChatComponentTranslation("message.autotorch." + key));
    }

    private static void chat(IChatComponent message) {
        if (Minecraft.getMinecraft().thePlayer != null) {
            Minecraft.getMinecraft().thePlayer.addChatMessage(message);
        }
    }

    private static final class Download {
        final UUID id;
        final Path target;
        final Path temporary;
        long offset;
        long lastPacket = System.nanoTime();

        Download(UUID id, Path target, Path temporary) {
            this.id = id;
            this.target = target;
            this.temporary = temporary;
        }
    }
}
