package com.sakurakugu.autotorch.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketBuffer;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaskExportPayloadTest {
    @Test
    void roundTripsOffersAndRequests() {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            for (String path : new String[] {"", "D:\\测试存档\\导出.json"}) {
                UUID id = UUID.randomUUID();
                new TaskExportPayload(id, path).write(buffer);
                TaskExportPayload offer = TaskExportPayload.decode(buffer);
                assertEquals(id, offer.exportId());
                assertEquals(path, offer.localPath());
            }
            UUID requestId = UUID.randomUUID();
            new TaskExportRequestPayload(requestId, 1L << 34).write(buffer);
            TaskExportRequestPayload request = TaskExportRequestPayload.decode(buffer);
            assertEquals(requestId, request.exportId());
            assertEquals(1L << 34, request.offset());
            for (boolean[] flags : new boolean[][] {{false, false}, {true, false}, {true, true}}) {
                new TaskHistoryPayload(flags[0], flags[1]).write(buffer);
                TaskHistoryPayload history = TaskHistoryPayload.decode(buffer);
                assertEquals(flags[0], history.export());
                assertEquals(flags[1], history.undo());
            }
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsFullAndFinalChunks() {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            for (int size : new int[] {0, 1, TaskExportChunkPayload.CHUNK_SIZE}) {
                byte[] data = new byte[size];
                new java.util.Random(7).nextBytes(data);
                UUID id = UUID.randomUUID();
                new TaskExportChunkPayload(id, 24576, data, size == 0, false).write(buffer);
                TaskExportChunkPayload result = TaskExportChunkPayload.decode(buffer);
                assertEquals(id, result.exportId());
                assertEquals(24576, result.offset());
                assertEquals(size == 0, result.last());
                assertFalse(result.failed());
                assertArrayEquals(data, result.data());
            }
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void rejectsOversizedChunks() {
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            new TaskExportChunkPayload(UUID.randomUUID(), 0,
                    new byte[TaskExportChunkPayload.CHUNK_SIZE + 1], false, false).write(buffer);
            assertThrows(DecoderException.class, () -> TaskExportChunkPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}