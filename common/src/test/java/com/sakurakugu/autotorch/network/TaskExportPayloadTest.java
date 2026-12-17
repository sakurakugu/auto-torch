package com.sakurakugu.autotorch.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 旧版自定义载荷需要验证写入与解码的对称性以及分块大小上限。 */
class TaskExportPayloadTest {
    @Test
    void roundTripsOffersAndRequests() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (String path : new String[] {"", "D:\\测试存档\\导出.json"}) {
                var offer = new TaskExportPayload(UUID.randomUUID(), path);
                offer.write(buffer);
                assertEquals(offer, TaskExportPayload.decode(buffer));
            }
            var request = new TaskExportRequestPayload(UUID.randomUUID(), 1L << 34);
            request.write(buffer);
            assertEquals(request, TaskExportRequestPayload.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void roundTripsFullAndFinalChunks() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (int size : new int[] {0, 1, TaskExportChunkPayload.CHUNK_SIZE}) {
                byte[] data = new byte[size];
                new java.util.Random(7).nextBytes(data);
                var chunk = new TaskExportChunkPayload(UUID.randomUUID(), 24576, data, size == 0, false);
                chunk.write(buffer);
                var result = TaskExportChunkPayload.decode(buffer);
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
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new TaskExportChunkPayload(UUID.randomUUID(), 0,
                    new byte[TaskExportChunkPayload.CHUNK_SIZE + 1], false, false).write(buffer);
            assertThrows(DecoderException.class, () -> TaskExportChunkPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
