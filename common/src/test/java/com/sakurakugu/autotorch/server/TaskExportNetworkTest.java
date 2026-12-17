package com.sakurakugu.autotorch.server;

import com.sakurakugu.autotorch.network.TaskExportChunkPayload;
import com.sakurakugu.autotorch.network.TaskExportRequestPayload;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaskExportNetworkTest {
    @TempDir Path directory;

    @Test
    void readsLargeFileInBoundedChunks() throws Exception {
        byte[] data = new byte[TaskExportChunkPayload.CHUNK_SIZE * 2 + 17];
        new java.util.Random(42).nextBytes(data);
        Path path = directory.resolve("export.json");
        Files.write(path, data);
        UUID id = UUID.randomUUID();
        for (int offset = 0; offset < data.length; offset += TaskExportChunkPayload.CHUNK_SIZE) {
            TaskExportChunkPayload chunk = TaskExportNetwork.readChunk(path,
                    new TaskExportRequestPayload(id, offset));
            assertEquals(id, chunk.exportId());
            assertEquals(offset, chunk.offset());
            assertFalse(chunk.failed());
            assertArrayEquals(Arrays.copyOfRange(data, offset,
                    Math.min(data.length, offset + TaskExportChunkPayload.CHUNK_SIZE)), chunk.data());
            assertEquals(offset + chunk.data().length == data.length, chunk.last());
        }
    }

    @Test
    void handlesEmptyFileAndExactEnd() throws Exception {
        Path path = Files.createFile(directory.resolve("empty.json"));
        TaskExportChunkPayload chunk = TaskExportNetwork.readChunk(path,
                new TaskExportRequestPayload(UUID.randomUUID(), 0));
        assertTrue(chunk.last());
        assertFalse(chunk.failed());
        assertEquals(0, chunk.data().length);
    }

    @Test
    void rejectsInvalidOffsetsAndMissingFiles() throws Exception {
        Path path = directory.resolve("export.json");
        Files.write(path, "{}".getBytes(StandardCharsets.UTF_8));
        for (long offset : new long[] {-1, 3, Long.MAX_VALUE}) {
            assertTrue(TaskExportNetwork.readChunk(path,
                    new TaskExportRequestPayload(UUID.randomUUID(), offset)).failed());
        }
        assertTrue(TaskExportNetwork.readChunk(directory.resolve("missing.json"),
                new TaskExportRequestPayload(UUID.randomUUID(), 0)).failed());
    }
}
