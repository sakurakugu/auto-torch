package com.sakurakugu.autotorch.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaskExportPayloadTest {
    @Test
    void roundTripsOffersAndRequests() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (String path : new String[] {"", "D:\\测试存档\\导出.json"}) {
                TaskExportPayload offer = new TaskExportPayload(UUID.randomUUID(), path);
                offer.write(buffer);
                TaskExportPayload decoded = TaskExportPayload.decode(buffer);
                assertEquals(offer.exportId(), decoded.exportId());
                assertEquals(offer.localPath(), decoded.localPath());
            }
            TaskExportRequestPayload request = new TaskExportRequestPayload(UUID.randomUUID(), 1L << 34);
            request.write(buffer);
            TaskExportRequestPayload decoded = TaskExportRequestPayload.decode(buffer);
            assertEquals(request.exportId(), decoded.exportId());
            assertEquals(request.offset(), decoded.offset());
            TaskHistoryPayload history = new TaskHistoryPayload(true, false);
            history.write(buffer);
            TaskHistoryPayload decodedHistory = TaskHistoryPayload.decode(buffer);
            assertEquals(history.export(), decodedHistory.export());
            assertEquals(history.undo(), decodedHistory.undo());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsFullAndFinalChunks() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (int size : new int[] {0, 1, TaskExportChunkPayload.CHUNK_SIZE}) {
                byte[] data = new byte[size];
                new java.util.Random(7).nextBytes(data);
                TaskExportChunkPayload chunk = new TaskExportChunkPayload(UUID.randomUUID(), 24576, data, size == 0, false);
                chunk.write(buffer);
                TaskExportChunkPayload result = TaskExportChunkPayload.decode(buffer);
                assertEquals(chunk.exportId(), result.exportId());
                assertEquals(chunk.offset(), result.offset());
                assertEquals(chunk.last(), result.last());
                assertFalse(result.failed());
                assertArrayEquals(data, result.data());
            }
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsOversizedChunks() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new TaskExportChunkPayload(UUID.randomUUID(), 0,
                    new byte[TaskExportChunkPayload.CHUNK_SIZE + 1], false, false).write(buffer);
            assertThrows(DecoderException.class, () -> TaskExportChunkPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
