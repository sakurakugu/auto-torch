package com.sakurakugu.autotorch.network;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** 客户端提交的照明任务配置；服务端收到后仍需进行完整的边界校验。 */
public final class StartLightingPayload implements AutoTorchPayload {
    public static final int MAX_EXCLUSIONS = 32;
    public static final ResourceLocation ID = new ResourceLocation(AutoTorch.MOD_ID + ":start_lighting");
    private final AreaZone selection;
    private final int maxTorches;
    private final int minSpacing;
    private final int lightThreshold;
    private final boolean consumeTorches;
    private final boolean undergroundOnly;
    private final String placementItem;
    private final int progressIntervalTicks;
    private final List<AreaZone> exclusions;
    private final boolean preventSlimes;
    private final String slimePreventionItem;
    private final boolean lightUnderwater;
    private final String underwaterItem;
    private final List<String> underwaterExcludedBiomes;
    private final boolean shallowUnderwater;

    public StartLightingPayload(
            AreaZone selection, int maxTorches, int minSpacing, int lightThreshold,
            boolean consumeTorches, boolean undergroundOnly, String placementItem, int progressIntervalTicks,
            List<AreaZone> exclusions, boolean preventSlimes, String slimePreventionItem,
            boolean lightUnderwater, String underwaterItem, List<String> underwaterExcludedBiomes, boolean shallowUnderwater
    ) {
        this.selection = selection;
        this.maxTorches = maxTorches;
        this.minSpacing = minSpacing;
        this.lightThreshold = lightThreshold;
        this.consumeTorches = consumeTorches;
        this.undergroundOnly = undergroundOnly;
        this.placementItem = placementItem;
        this.progressIntervalTicks = progressIntervalTicks;
        // 固化列表，避免编码或异步处理期间调用方继续修改数据。
        this.exclusions = Collections.unmodifiableList(new ArrayList<>(exclusions));
        this.preventSlimes = preventSlimes;
        this.slimePreventionItem = slimePreventionItem;
        this.lightUnderwater = lightUnderwater;
        this.underwaterItem = underwaterItem;
        this.underwaterExcludedBiomes = Collections.unmodifiableList(new ArrayList<>(underwaterExcludedBiomes));
        this.shallowUnderwater = shallowUnderwater;
    }

    public AreaZone selection() { return selection; }
    public int maxTorches() { return maxTorches; }
    public int minSpacing() { return minSpacing; }
    public int lightThreshold() { return lightThreshold; }
    public boolean consumeTorches() { return consumeTorches; }
    public boolean undergroundOnly() { return undergroundOnly; }
    public String placementItem() { return placementItem; }
    public int progressIntervalTicks() { return progressIntervalTicks; }
    public List<AreaZone> exclusions() { return exclusions; }
    public boolean preventSlimes() { return preventSlimes; }
    public String slimePreventionItem() { return slimePreventionItem; }
    public boolean lightUnderwater() { return lightUnderwater; }
    public String underwaterItem() { return underwaterItem; }
    public List<String> underwaterExcludedBiomes() { return underwaterExcludedBiomes; }
    public boolean shallowUnderwater() { return shallowUnderwater; }

    public static StartLightingPayload decode(FriendlyByteBuf buffer) {
        return new StartLightingPayload(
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

    @Override
    public void write(FriendlyByteBuf buffer) {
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

    private static List<String> readBiomes(FriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > UnderwaterLightingRules.MAX_EXCLUDED_BIOMES) {
            throw new DecoderException("Invalid Auto Torch biome count: " + count);
        }
        List<String> biomes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) biomes.add(buffer.readUtf(256));
        return biomes;
    }

    private static void writeZone(FriendlyByteBuf buffer, AreaZone zone) {
        buffer.writeByte(zone.shape().ordinal());
        buffer.writeBlockPos(zone.first());
        buffer.writeBlockPos(zone.second());
    }

    private static AreaZone readZone(FriendlyByteBuf buffer) {
        int shapeId = buffer.readUnsignedByte();
        AreaShape[] shapes = AreaShape.values();
        if (shapeId >= shapes.length) {
            throw new DecoderException("Invalid Auto Torch area shape: " + shapeId);
        }
        return new AreaZone(shapes[shapeId], buffer.readBlockPos(), buffer.readBlockPos());
    }

    private static List<AreaZone> readExclusions(FriendlyByteBuf buffer) {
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
    public ResourceLocation id() {
        return ID;
    }
}

