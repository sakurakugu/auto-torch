package com.sakurakugu.autotorch.network;

import java.util.Collections;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraft.network.PacketBuffer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UnderwaterPayloadTest {
    @Test
    void taskAndStatusRoundTripAllUnderwaterSettings() {
        AreaZone zone = new AreaZone(AreaShape.BOX, BlockPos.ORIGIN, new BlockPos(9, 9, 9));
        StartLightingPayload payload = new StartLightingPayload(zone, 128, 8, 0, true, false, "minecraft:torch", 10,
                Collections.singletonList(zone), true, "minecraft:rail", true, "minecraft:glowstone", Collections.singletonList("minecraft:ocean"), true);
        TaskStatusPayload status = new TaskStatusPayload(true, 76, 12, "minecraft:torch", 6, "minecraft:rail", 8, "minecraft:glowstone");
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            payload.write(buffer);
            status.write(buffer);
            StartLightingPayload decoded = StartLightingPayload.decode(buffer);
            assertTrue(decoded.shallowUnderwater());
            TaskStatusPayload decodedStatus = TaskStatusPayload.decode(buffer);
            assertTrue(decoded.lightUnderwater());
            assertEquals(payload.underwaterItem(), decoded.underwaterItem());
            assertEquals(payload.underwaterExcludedBiomes(), decoded.underwaterExcludedBiomes());
            assertEquals(8, decodedStatus.underwaterPlaced());
            assertEquals(status.underwaterItem(), decodedStatus.underwaterItem());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void decoderRejectsOversizedBiomeLists() {
        AreaZone zone = new AreaZone(AreaShape.BOX, BlockPos.ORIGIN, BlockPos.ORIGIN);
        StartLightingPayload payload = new StartLightingPayload(zone, 0, 8, 0, false, false, "minecraft:torch", 10,
                Collections.emptyList(), false, "minecraft:rail", true, "minecraft:glowstone", Collections.nCopies(257, "minecraft:ocean"), false);
        PacketBuffer buffer = new PacketBuffer(Unpooled.buffer());
        try {
            payload.write(buffer);
            assertThrows(DecoderException.class, () -> StartLightingPayload.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
