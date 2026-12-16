package com.sakurakugu.autotorch.network;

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
        AreaZone zone = new AreaZone(AreaShape.BOX, BlockPos.ZERO, new BlockPos(9, 9, 9));
        StartLightingPayload payload = new StartLightingPayload(zone, 128, 8, 0, true, false, "minecraft:torch", 10,
                Collections.singletonList(zone), true, "minecraft:rail", true, "minecraft:lantern", Collections.singletonList("minecraft:ocean"), true);
        TaskStatusPayload status = new TaskStatusPayload(true, 76, 12, "minecraft:torch", 6, "minecraft:rail", 8, "minecraft:lantern");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            payload.write(buffer);
            status.write(buffer);
            StartLightingPayload decoded = StartLightingPayload.decode(buffer);
            assertTrue(decoded.shallowUnderwater());
            TaskStatusPayload decodedStatus = TaskStatusPayload.decode(buffer);
            FriendlyByteBuf expected = new FriendlyByteBuf(Unpooled.buffer());
            FriendlyByteBuf roundTrip = new FriendlyByteBuf(Unpooled.buffer());
            try {
                payload.write(expected);
                status.write(expected);
                decoded.write(roundTrip);
                decodedStatus.write(roundTrip);
                assertEquals(expected, roundTrip);
            } finally {
                expected.release();
                roundTrip.release();
            }
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decoderRejectsOversizedBiomeLists() {
        AreaZone zone = new AreaZone(AreaShape.BOX, BlockPos.ZERO, BlockPos.ZERO);
        StartLightingPayload payload = new StartLightingPayload(zone, 0, 8, 0, false, false, "minecraft:torch", 10,
                Collections.emptyList(), false, "minecraft:rail", true, "minecraft:lantern", Collections.nCopies(257, "minecraft:ocean"), false);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            payload.write(buffer);
            assertThrows(DecoderException.class, () -> StartLightingPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
