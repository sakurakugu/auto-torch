package com.sakurakugu.autotorch;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** 导出文件用 GZip 压缩存储；另存到本地时由客户端解压为明文 JSON。 */
public final class TaskExportCompression {
    private static final int BUFFER_SIZE = 8192;

    private TaskExportCompression() { }

    /** 把明文 JSON 压缩为 GZip 字节。 */
    public static byte[] compress(byte[] data) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(data);
        }
        return output.toByteArray();
    }

    /** 解压一整份 GZip 字节。 */
    public static byte[] decompress(byte[] data) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            copy(gzip, output);
            return output.toByteArray();
        }
    }

    /** 把下载完成的压缩文件解压到目标文件；先写临时文件再替换，失败时保留原目标文件。 */
    public static void decompress(Path compressed, Path target) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), ".autotorch-", ".json.tmp");
        try {
            try (GZIPInputStream input = new GZIPInputStream(Files.newInputStream(compressed));
                 OutputStream output = Files.newOutputStream(temporary)) {
                copy(input, output);
            }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException exception) {
            try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            throw exception;
        }
    }

    /** 1.8 的 InputStream 还没有 transferTo，这里手动复制缓冲流。 */
    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[BUFFER_SIZE];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
    }
}
