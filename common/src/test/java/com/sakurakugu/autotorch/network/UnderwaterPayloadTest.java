package com.sakurakugu.autotorch.network;

import java.util.List;
import java.util.Collections;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UnderwaterPayloadTest {
    @Test
    void taskAndStatusRoundTripAllUnderwaterSettings() {
        var zone = new AreaZone(AreaShape.BOX, BlockPos.ZERO, new BlockPos(9, 9, 9));
        var payload = new StartLightingPayload(zone, 128, 8, 0, true, false, "minecraft:torch", 10,
                List.of(zone), true, "minecraft:rail", true, "minecraft:lantern", List.of("minecraft:ocean"), true);
        var status = new TaskStatusPayload(true, 76, 12, "minecraft:torch", 6, "minecraft:rail", 8, "minecraft:lantern");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            StartLightingPayload.STREAM_CODEC.encode(buffer, payload);
            TaskStatusPayload.STREAM_CODEC.encode(buffer, status);
            assertEquals(payload, StartLightingPayload.STREAM_CODEC.decode(buffer));
            assertEquals(status, TaskStatusPayload.STREAM_CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decoderRejectsOversizedBiomeLists() {
        var zone = new AreaZone(AreaShape.BOX, BlockPos.ZERO, BlockPos.ZERO);
        var payload = new StartLightingPayload(zone, 0, 8, 0, false, false, "minecraft:torch", 10,
                List.of(), false, "minecraft:rail", true, "minecraft:lantern", Collections.nCopies(257, "minecraft:ocean"), false);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            StartLightingPayload.STREAM_CODEC.encode(buffer, payload);
            assertThrows(DecoderException.class, () -> StartLightingPayload.STREAM_CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
