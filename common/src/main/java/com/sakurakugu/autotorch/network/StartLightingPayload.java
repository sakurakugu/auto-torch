package com.sakurakugu.autotorch.network;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.sakurakugu.autotorch.AutoTorch;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;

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

    public static StartLightingPayload decode(PacketBuffer buffer) {
        return new StartLightingPayload(
                readZone(buffer),
                buffer.readVarIntFromBuffer(),
                buffer.readVarIntFromBuffer(),
                buffer.readVarIntFromBuffer(),
                buffer.readBoolean(),
                buffer.readBoolean(),
                PacketStrings.read(buffer, 256),
                buffer.readVarIntFromBuffer(),
                readExclusions(buffer),
                buffer.readBoolean(),
                PacketStrings.read(buffer, 256),
                buffer.readBoolean(),
                PacketStrings.read(buffer, 256),
                readBiomes(buffer),
                buffer.readBoolean()
        );
    }

    @Override
    public void write(PacketBuffer buffer) {
        writeZone(buffer, selection);
        buffer.writeVarIntToBuffer(maxTorches);
        buffer.writeVarIntToBuffer(minSpacing);
        buffer.writeVarIntToBuffer(lightThreshold);
        buffer.writeBoolean(consumeTorches);
        buffer.writeBoolean(undergroundOnly);
        // 1.7.10 的 String 写入方法为 writeStringToBuffer，长度上限由读取侧的 readStringFromBuffer(maxLength) 限制。
        PacketStrings.write(buffer, placementItem);
        buffer.writeVarIntToBuffer(progressIntervalTicks);
        buffer.writeVarIntToBuffer(exclusions.size());
        for (AreaZone exclusion : exclusions) {
            writeZone(buffer, exclusion);
        }
        buffer.writeBoolean(preventSlimes);
        PacketStrings.write(buffer, slimePreventionItem);
        buffer.writeBoolean(lightUnderwater);
        PacketStrings.write(buffer, underwaterItem);
        buffer.writeVarIntToBuffer(underwaterExcludedBiomes.size());
        for (String biome : underwaterExcludedBiomes) PacketStrings.write(buffer, biome);
        buffer.writeBoolean(shallowUnderwater);
    }

    private static List<String> readBiomes(PacketBuffer buffer) {
        int count = buffer.readVarIntFromBuffer();
        if (count < 0 || count > com.sakurakugu.autotorch.UnderwaterLightingRules.MAX_EXCLUDED_BIOMES) {
            throw new DecoderException("Invalid Auto Torch biome count: " + count);
        }
        List<String> biomes = new ArrayList<>(count);
        for (int index = 0; index < count; index++) biomes.add(PacketStrings.read(buffer, 256));
        return biomes;
    }

    private static void writeZone(PacketBuffer buffer, AreaZone zone) {
        buffer.writeByte(zone.shape().ordinal());
        writePosition(buffer, zone.first());
        writePosition(buffer, zone.second());
    }

    private static AreaZone readZone(PacketBuffer buffer) {
        int shapeId = buffer.readUnsignedByte();
        AreaShape[] shapes = AreaShape.values();
        if (shapeId >= shapes.length) {
            throw new DecoderException("Invalid Auto Torch area shape: " + shapeId);
        }
        return new AreaZone(shapes[shapeId], readPosition(buffer), readPosition(buffer));
    }

    private static void writePosition(PacketBuffer buffer, com.sakurakugu.autotorch.compat.BlockPos pos) {
        buffer.writeInt(pos.getX());
        buffer.writeInt(pos.getY());
        buffer.writeInt(pos.getZ());
    }

    private static com.sakurakugu.autotorch.compat.BlockPos readPosition(PacketBuffer buffer) {
        return new com.sakurakugu.autotorch.compat.BlockPos(
                buffer.readInt(), buffer.readInt(), buffer.readInt());
    }

    private static List<AreaZone> readExclusions(PacketBuffer buffer) {
        int count = buffer.readVarIntFromBuffer();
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
