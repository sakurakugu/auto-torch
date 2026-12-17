package com.sakurakugu.autotorch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskExportCompressionTest {
    private static final byte[] JSON = ("{\"status\":\"已完成\",\"placements\":[\n"
            + "{\"x\":1,\"restored\":false},{\"x\":2,\"restored\":false}]}")
            .getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path directory;

    @Test
    void roundTripsJsonBytes() throws Exception {
        byte[] compressed = TaskExportCompression.compress(JSON);
        assertFalse(java.util.Arrays.equals(JSON, compressed));
        assertArrayEquals(JSON, TaskExportCompression.decompress(compressed));
    }

    @Test
    void decompressesIntoChosenTargetAndOverwritesOldFile() throws Exception {
        Path compressed = directory.resolve("export.json.gz");
        Path target = directory.resolve("导出.json");
        Files.write(compressed, TaskExportCompression.compress(JSON));
        Files.write(target, "旧文件".getBytes(StandardCharsets.UTF_8));

        TaskExportCompression.decompress(compressed, target);

        assertArrayEquals(JSON, Files.readAllBytes(target));
        assertTrue(Files.exists(compressed));
        try (Stream<Path> files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void keepsExistingTargetWhenCompressedDataIsBroken() throws Exception {
        Path compressed = directory.resolve("broken.json.gz");
        Path target = directory.resolve("target.json");
        Files.write(compressed, "not gzip".getBytes(StandardCharsets.UTF_8));
        Files.write(target, "保留原内容".getBytes(StandardCharsets.UTF_8));

        assertThrows(IOException.class, () -> TaskExportCompression.decompress(compressed, target));

        assertEquals("保留原内容", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        try (Stream<Path> files = Files.list(directory)) {
            assertEquals(2, files.count());
        }
    }
}
