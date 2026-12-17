package com.sakurakugu.autotorch.client;

import com.sakurakugu.autotorch.TaskExportCompression;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
        var text = Component.translatable("message.autotorch.history_exported");
        if (Minecraft.getInstance().hasSingleplayerServer() && !payload.localPath().isEmpty()) {
            text.append(" ").append(copyPath(payload.localPath()));
        }
        text.append(" ").append(Component.translatable("message.autotorch.history_save_as")
                .withStyle(style -> style.withColor(ChatFormatting.GREEN).withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/autotorch task save " + payload.exportId()))));
        chat(text);
    }

    static Component copyPath(String path) {
        return Component.literal(path).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true).withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, path))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.translatable("message.autotorch.history_copy_path"))));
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
        String defaultPath = minecraft.gameDirectory.toPath().toAbsolutePath()
                .resolve("autotorch-" + id + ".json").toString();
        // 1.20.1 还没有 LWJGL 的 SDL 绑定，改用 tinyfd 的原生保存对话框。
        String destination;
        try {
            destination = TinyFileDialogs.tinyfd_saveFileDialog(
                    Component.translatable("screen.autotorch.export_task").getString(), defaultPath, null, null);
        } catch (RuntimeException | LinkageError exception) {
            choosing = false;
            message("history_download_failed");
            return 1;
        }
        choosing = false;
        if (destination == null || destination.isEmpty()) return 1;
        try {
            Path target = Path.of(destination).toAbsolutePath();
            Path temporary = Files.createTempFile(target.getParent(), ".autotorch-", ".tmp");
            download = new Download(id, target, temporary);
            PlatformNetworking.sendToServer(new TaskExportRequestPayload(id, 0));
        } catch (IOException | RuntimeException exception) {
            discard();
            message("history_download_failed");
        }
        return 1;
    }

    /** 服务端转发了聊天栏“另存为”命令后，在客户端打开保存对话框。 */
    public static void open(UUID id) {
        save(id.toString());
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
                chat(Component.translatable("message.autotorch.history_saved",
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

    private static void chat(Component message) {
        // 1.20.1 的客户端还没有统一的聊天监听器入口，直接交给本地玩家显示即可。
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.sendSystemMessage(message);
    }

    private static void message(String key) {
        chat(Component.translatable("message.autotorch." + key));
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
