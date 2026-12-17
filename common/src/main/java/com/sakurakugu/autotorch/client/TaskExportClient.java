package com.sakurakugu.autotorch.client;

import com.sakurakugu.autotorch.TaskExportCompression;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraft.util.text.event.HoverEvent;

import javax.swing.SwingUtilities;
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

/** 下载完成后在客户端解压成明文 JSON；旧版没有 SDL，另存为使用 AWT 文件对话框。 */
public final class TaskExportClient {
    private static final Set<UUID> OFFERS = new LinkedHashSet<>();
    private static Object connection;
    private static boolean choosing;
    private static volatile DialogResult dialogResult;
    private static Object dialogConnection;
    private static Download download;

    private TaskExportClient() { }

    public static void tick() {
        Object current = Minecraft.getMinecraft().getConnection();
        if (connection != current) {
            connection = current;
            OFFERS.clear();
            discard();
        }
        DialogResult result = dialogResult;
        if (result != null) {
            dialogResult = null;
            choosing = false;
            if (result.failed()) message("history_download_failed");
            if (result.destination() != null && connection == dialogConnection) {
                try {
                    Path target = Paths.get(result.destination()).toAbsolutePath();
                    Path temporary = Files.createTempFile(target.getParent(), ".autotorch-", ".tmp");
                    download = new Download(result.id(), target, temporary);
                    PlatformNetworking.sendToServer(new TaskExportRequestPayload(result.id(), 0));
                } catch (IOException | RuntimeException exception) {
                    discard();
                    message("history_download_failed");
                }
            }
            dialogConnection = null;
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
        ITextComponent text = new TextComponentTranslation("message.autotorch.history_exported");
        if (Minecraft.getMinecraft().isIntegratedServerRunning() && !payload.localPath().isEmpty()) {
            text.appendSibling(new TextComponentString(" "));
            text.appendSibling(copyPath(payload.localPath()));
        }
        text.appendSibling(new TextComponentString(" "));
        text.appendSibling(new TextComponentTranslation("message.autotorch.history_save_as")
                .setStyle(new Style().setColor(TextFormatting.GREEN).setUnderlined(true)
                        .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/autotorch task save " + payload.exportId()))));
        chat(text);
    }

    static ITextComponent copyPath(String path) {
        // 1.12.2 没有复制到剪贴板的点击动作，改为执行本地隐藏命令写入剪贴板。
        return new TextComponentString(path).setStyle(new Style().setColor(TextFormatting.AQUA)
                .setUnderlined(true)
                .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                        "/autotorch task copypath " + path))
                .setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new TextComponentTranslation("message.autotorch.history_copy_path"))));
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
        final Minecraft minecraft = Minecraft.getMinecraft();
        dialogConnection = connection;
        final UUID dialogId = id;
        String defaultPath = minecraft.mcDataDir.toPath().toAbsolutePath()
                .resolve("autotorch-" + id + ".json").toString();
        final File defaultFile = new File(defaultPath);
        // AWT 的 FileDialog 是模态窗口：在事件分发线程打开，tick 中读取选择结果，避免阻塞渲染。
        SwingUtilities.invokeLater(() -> {
            String destination = null;
            boolean failed = false;
            FileDialog dialog = null;
            try {
                dialog = new FileDialog((Frame) null, "Auto Torch", FileDialog.SAVE);
                dialog.setDirectory(defaultFile.getParent());
                dialog.setFile(defaultFile.getName());
                dialog.setVisible(true);
                if (dialog.getFile() != null) {
                    destination = new File(dialog.getDirectory(), dialog.getFile()).getAbsolutePath();
                }
            } catch (Throwable exception) {
                failed = true;
            } finally {
                if (dialog != null) dialog.dispose();
            }
            dialogResult = new DialogResult(dialogId, destination, failed);
        });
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
                chat(new TextComponentTranslation("message.autotorch.history_saved",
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
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) {
            minecraft.thePlayer.addChatMessage(new TextComponentTranslation("message.autotorch." + key));
        }
    }

    private static void chat(ITextComponent message) {
        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) {
            minecraft.thePlayer.addChatMessage(message);
        }
    }

    private static final class DialogResult {
        final UUID id;
        final String destination;
        final boolean failed;

        DialogResult(UUID id, String destination, boolean failed) {
            this.id = id;
            this.destination = destination;
            this.failed = failed;
        }

        UUID id() { return id; }
        String destination() { return destination; }
        boolean failed() { return failed; }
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