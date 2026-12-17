package com.sakurakugu.autotorch.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TaskExportPayloadTest {
    @Test
    void roundTripsOffersAndRequests() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (String path : new String[] {"", "D:\\测试存档\\导出.json"}) {
                var offer = new TaskExportPayload(UUID.randomUUID(), path);
                TaskExportPayload.STREAM_CODEC.encode(buffer, offer);
                assertEquals(offer, TaskExportPayload.STREAM_CODEC.decode(buffer));
            }
            var request = new TaskExportRequestPayload(UUID.randomUUID(), 1L << 34);
            TaskExportRequestPayload.STREAM_CODEC.encode(buffer, request);
            assertEquals(request, TaskExportRequestPayload.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsFullAndFinalChunks() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (int size : new int[] {0, 1, TaskExportChunkPayload.CHUNK_SIZE}) {
                byte[] data = new byte[size];
                new java.util.Random(7).nextBytes(data);
                var chunk = new TaskExportChunkPayload(UUID.randomUUID(), 24576, data, size == 0, false);
                TaskExportChunkPayload.STREAM_CODEC.encode(buffer, chunk);
                var result = TaskExportChunkPayload.STREAM_CODEC.decode(buffer);
                assertEquals(chunk.id(), result.id());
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
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            TaskExportChunkPayload.STREAM_CODEC.encode(buffer, new TaskExportChunkPayload(UUID.randomUUID(), 0,
                    new byte[TaskExportChunkPayload.CHUNK_SIZE + 1], false, false));
            assertThrows(DecoderException.class, () -> TaskExportChunkPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
