package com.sakurakugu.autotorch.network;

import java.util.List;
import java.util.Collections;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UnderwaterPayloadTest {
    @Test
    void taskAndStatusRoundTripAllUnderwaterSettings() {
        var zone = new AreaZone(AreaShape.BOX, BlockPos.ZERO, new BlockPos(9, 9, 9));
        var payload = new StartLightingPayload(zone, 128, 8, 0, true, false, "minecraft:torch", 10,
                List.of(zone), true, "minecraft:rail", true, "minecraft:lantern", List.of("minecraft:ocean"), true);
        var status = new TaskStatusPayload(true, 76, 12, "minecraft:torch", 6, "minecraft:rail", 8, "minecraft:lantern");
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            payload.write(buffer);
            status.write(buffer);
            var decoded = StartLightingPayload.decode(buffer);
            var decodedStatus = TaskStatusPayload.decode(buffer);
            var roundTrip = new FriendlyByteBuf(Unpooled.buffer());
            var expected = new FriendlyByteBuf(Unpooled.buffer());
            try {
                decoded.write(roundTrip);
                decodedStatus.write(roundTrip);
                payload.write(expected);
                status.write(expected);
                assertEquals(expected, roundTrip);
            } finally {
                roundTrip.release();
                expected.release();
            }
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
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            payload.write(buffer);
            assertThrows(DecoderException.class, () -> StartLightingPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
