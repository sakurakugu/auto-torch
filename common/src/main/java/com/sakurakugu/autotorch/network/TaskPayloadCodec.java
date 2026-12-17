package com.sakurakugu.autotorch.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketBuffer;

import java.util.UUID;

/** 1.7.10 的 PacketBuffer 缺少 UUID 与带长度校验的字节数组 API，统一在这里补齐。 */
final class TaskPayloadCodec {
    private TaskPayloadCodec() { }

    static void writeUuid(PacketBuffer buffer, UUID id) {
        buffer.writeLong(id.getMostSignificantBits());
        buffer.writeLong(id.getLeastSignificantBits());
    }

    static UUID readUuid(PacketBuffer buffer) {
        return new UUID(buffer.readLong(), buffer.readLong());
    }

    static void writeByteArray(PacketBuffer buffer, byte[] data) {
        buffer.writeVarIntToBuffer(data.length);
        buffer.writeBytes(data);
    }

    static byte[] readByteArray(PacketBuffer buffer, int maxLength) {
        int length = buffer.readVarIntFromBuffer();
        if (length < 0 || length > maxLength) {
            throw new DecoderException("ByteArray with size " + length + " is bigger than allowed " + maxLength);
        }
        byte[] data = new byte[length];
        buffer.readBytes(data);
        return data;
    }
}
