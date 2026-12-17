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
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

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
    private static SDL_DialogFileCallback dialogCallback;
    private static volatile DialogResult dialogResult;
    private static Object dialogConnection;
    private static UUID dialogId;
    private static Download download;

    private TaskExportClient() { }

    public static void tick() {
        Object current = Minecraft.getInstance().getConnection();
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
                    Path target = Path.of(result.destination()).toAbsolutePath();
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
        OFFERS.add(payload.id());
        if (OFFERS.size() > 64) OFFERS.remove(OFFERS.iterator().next());
        var text = Component.translatable("message.autotorch.history_exported");
        if (Minecraft.getInstance().hasSingleplayerServer() && !payload.localPath().isEmpty()) {
            text.append(" ").append(copyPath(payload.localPath()));
        }
        text.append(" ").append(Component.translatable("message.autotorch.history_save_as")
                .withStyle(style -> style.withColor(ChatFormatting.GREEN).withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand("/autotorch task save " + payload.id()))));
        Minecraft.getInstance().gui.chatListener().handleSystemMessage(text, false);
    }

    static Component copyPath(String path) {
        return Component.literal(path).withStyle(style -> style.withColor(ChatFormatting.AQUA)
                .withUnderlined(true).withClickEvent(new ClickEvent.CopyToClipboard(path))
                .withHoverEvent(new HoverEvent.ShowText(Component.translatable("message.autotorch.history_copy_path"))));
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
        dialogConnection = connection;
        String defaultPath = minecraft.gameDirectory.toPath().toAbsolutePath()
                .resolve("autotorch-" + id + ".json").toString();
        dialogId = id;
        if (dialogCallback == null) {
            dialogCallback = SDL_DialogFileCallback.create((userdata, filelist, filter) -> {
                String destination = filelist == 0 || MemoryUtil.memGetAddress(filelist) == 0 ? null
                        : MemoryUtil.memUTF8(MemoryUtil.memGetAddress(filelist));
                dialogResult = new DialogResult(dialogId, destination, filelist == 0);
            });
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var filters = SDL_DialogFileFilter.calloc(1, stack);
            filters.get(0).name(stack.UTF8("JSON")).pattern(stack.UTF8("json"));
            SDLDialog.SDL_ShowSaveFileDialog(dialogCallback, 0, minecraft.getWindow().handle(), filters, defaultPath);
        } catch (RuntimeException | LinkageError exception) {
            choosing = false;
            dialogConnection = null;
            message("history_download_failed");
        }
        return 1;
    }

    public static void receive(TaskExportChunkPayload payload) {
        tick();
        if (download == null || !download.id.equals(payload.id()) || download.offset != payload.offset()) return;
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
                Minecraft.getInstance().gui.chatListener().handleSystemMessage(Component.translatable(
                        "message.autotorch.history_saved", copyPath(download.target.toString())), false);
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
        Minecraft.getInstance().gui.chatListener().handleSystemMessage(Component.translatable("message.autotorch." + key), false);
    }

    private record DialogResult(UUID id, String destination, boolean failed) { }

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
