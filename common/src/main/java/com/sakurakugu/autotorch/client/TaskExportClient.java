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

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public final class TaskExportClient {
    private static final Set<UUID> OFFERS = new LinkedHashSet<>();
    private static Object connection;
    private static boolean choosing;
    private static Download download;

    private TaskExportClient() { }

    public static void tick() {
        Object current = Minecraft.getInstance().getConnection();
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
        ITextComponent text = new TextComponentTranslation("message.autotorch.history_exported");
        if (Minecraft.getInstance().isSingleplayer() && !payload.localPath().isEmpty()) {
            text.appendSibling(new TextComponentString(" ")).appendSibling(copyPath(payload.localPath()));
        }
        text.appendSibling(new TextComponentString(" ")).appendSibling(
                new TextComponentTranslation("message.autotorch.history_save_as")
                        .setStyle(new Style().setColor(TextFormatting.GREEN).setUnderlined(true)
                                .setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                        "/autotorch task save " + payload.exportId()))));
        chat(text);
    }

    /** 1.13.2 的 ClickEvent 没有复制到剪贴板动作，改为点击后把路径填入聊天输入框。 */
    static ITextComponent copyPath(String path) {
        return new TextComponentString(path).setStyle(new Style().setColor(TextFormatting.AQUA)
                .setUnderlined(true)
                .setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, path))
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
        Minecraft minecraft = Minecraft.getInstance();
        // 1.13.2 的客户端入口静态设置 java.awt.headless=true，且 AWT 的 headless 状态在首次访问时缓存；
        // 打开原生保存对话框前临时改写该属性，否则 FileDialog 会抛 HeadlessException。
        String previousHeadless = System.getProperty("java.awt.headless");
        System.setProperty("java.awt.headless", "false");
        String destination;
        try {
            FileDialog dialog = new FileDialog((Frame) null,
                    new TextComponentTranslation("screen.autotorch.export_task").getUnformattedComponentText(),
                    FileDialog.SAVE);
            dialog.setDirectory(minecraft.gameDir.toPath().toAbsolutePath().toString());
            dialog.setFile("autotorch-" + id + ".json");
            dialog.setVisible(true);
            String directory = dialog.getDirectory();
            String file = dialog.getFile();
            dialog.dispose();
            destination = directory == null || file == null ? null : Paths.get(directory, file).toString();
        } catch (RuntimeException | LinkageError exception) {
            choosing = false;
            message("history_download_failed");
            return 1;
        } finally {
            if (previousHeadless == null) System.clearProperty("java.awt.headless");
            else System.setProperty("java.awt.headless", previousHeadless);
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
        chat(new TextComponentTranslation("message.autotorch." + key));
    }

    private static void chat(ITextComponent text) {
        if (Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.sendMessage(text);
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
