package com.sakurakugu.autotorch.network;

import java.util.ArrayList;
import java.util.List;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端提交的照明任务配置；服务端收到后仍需进行完整的边界校验。 */
public record StartLightingPayload(
        AreaZone selection,
        int maxTorches,
        int minSpacing,
        int lightThreshold,
        boolean consumeTorches,
        boolean undergroundOnly,
        String placementItem,
        int progressIntervalTicks,
        List<AreaZone> exclusions,
        boolean preventSlimes,
        String slimePreventionItem,
        boolean lightUnderwater,
        String underwaterItem,
        List<String> underwaterExcludedBiomes,
        boolean shallowUnderwater
) implements CustomPacketPayload {
    public static final int MAX_EXCLUSIONS = 32;
    public static final Type<StartLightingPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(AutoTorch.MOD_ID, "start_lighting")
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, StartLightingPayload> STREAM_CODEC =
            CustomPacketPayload.codec(StartLightingPayload::write, StartLightingPayload::new);

    private StartLightingPayload(RegistryFriendlyByteBuf buffer) {
        this(
                readZone(buffer),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readVarInt(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                buffer.readUtf(256),
                buffer.readVarInt(),
                readExclusions(buffer),
                buffer.readBoolean(),
                buffer.readUtf(256),
                buffer.readBoolean(),
                buffer.readUtf(256),
                readBiomes(buffer),
                buffer.readBoolean()
        );
    }

    public StartLightingPayload {
        // 固化坐标与列表，避免编码或异步处理期间调用方继续修改数据。
        exclusions = List.copyOf(exclusions);
        underwaterExcludedBiomes = List.copyOf(underwaterExcludedBiomes);
    }

    private void write(RegistryFriendlyByteBuf buffer) {
        writeZone(buffer, selection);
        buffer.writeVarInt(maxTorches);
        buffer.writeVarInt(minSpacing);
        buffer.writeVarInt(lightThreshold);
        buffer.writeBoolean(consumeTorches);
        buffer.writeBoolean(undergroundOnly);
        buffer.writeUtf(placementItem, 256);
        buffer.writeVarInt(progressIntervalTicks);
        buffer.writeVarInt(exclusions.size());
        for (AreaZone exclusion : exclusions) {
            writeZone(buffer, exclusion);
        }
        buffer.writeBoolean(preventSlimes);
        buffer.writeUtf(slimePreventionItem, 256);
        buffer.writeBoolean(lightUnderwater);
        buffer.writeUtf(underwaterItem, 256);
        buffer.writeVarInt(underwaterExcludedBiomes.size());
        for (String biome : underwaterExcludedBiomes) buffer.writeUtf(biome, 256);
        buffer.writeBoolean(shallowUnderwater);
    }

    private static List<String> readBiomes(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > UnderwaterLightingRules.MAX_EXCLUDED_BIOMES) {
            throw new DecoderException("Invalid Auto Torch biome count: " + count);
        }
        List<String> biomes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) biomes.add(buffer.readUtf(256));
        return biomes;
    }

    private static void writeZone(RegistryFriendlyByteBuf buffer, AreaZone zone) {
        buffer.writeByte(zone.shape().ordinal());
        buffer.writeBlockPos(zone.first());
        buffer.writeBlockPos(zone.second());
    }

    private static AreaZone readZone(RegistryFriendlyByteBuf buffer) {
        int shapeId = buffer.readUnsignedByte();
        AreaShape[] shapes = AreaShape.values();
        if (shapeId >= shapes.length) {
            throw new DecoderException("Invalid Auto Torch area shape: " + shapeId);
        }
        return new AreaZone(shapes[shapeId], buffer.readBlockPos(), buffer.readBlockPos());
    }

    private static List<AreaZone> readExclusions(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        // 在分配列表前限制数量，防止恶意数据包造成过量内存分配。
        if (count < 0 || count > MAX_EXCLUSIONS) {
            throw new DecoderException("Invalid Auto Torch exclusion count: " + count);
        }
        List<AreaZone> exclusions = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            exclusions.add(readZone(buffer));
        }
        return exclusions;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
