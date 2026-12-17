package com.sakurakugu.autotorch.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Collectors;

import com.sakurakugu.autotorch.AutoTorchRules;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.LightingTaskPhase;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;

/** 单个玩家的增量照明任务，通过每刻预算避免大选区阻塞服务端线程。 */
final class LightingTask {
    private static final int PROGRESS_BAR_LENGTH = 20;
    private static final int UPDATE_ALL = 3;

    private final ServerLevel level;
    private final AreaZone selection;
    private final BlockPos min;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final long volume;
    private final long permutationStart;
    private final long permutationStep;
    private final int maxTorches;
    private final int configuredSpacing;
    private final int secondPassMinimumSpacing; // 第二轮补点的间距下限
    private final int lightThreshold;
    private final boolean consumeTorches;
    private final boolean undergroundOnly;
    private final BlockItem placementItem;
    private final int progressUpdateIntervalTicks;
    private final AreaZoneIndex exclusions;
    private final Random random;
    private final SlimePreventionPass slimePrevention;
    private final UnderwaterLightingPass underwater;
    final LightingTaskResult result;
    private final Map<Long, List<BlockPos>> placedByCell = new HashMap<>();

    // scanIndex 在当前扫描轮次中的位置；第二轮会缩短间距以补齐遗漏暗区。
    private long scanIndex;
    private int pass;
    private int placed;
    private int skippedUnloaded;
    private int ticksUntilProgressUpdate;

    LightingTask(
            ServerLevel level,
            AreaZone selection,
            BlockPos scanMin,
            BlockPos scanMax,
            int maxTorches,
            int configuredSpacing,
            int secondPassMinimumSpacing,
            int lightThreshold,
            boolean consumeTorches,
            boolean undergroundOnly,
            BlockItem placementItem,
            int progressUpdateIntervalTicks,
            List<AreaZone> exclusions,
            UUID playerId,
            boolean preventSlimes,
            BlockItem slimePreventionItem,
            boolean lightUnderwater,
            BlockItem underwaterItem,
            List<String> underwaterExcludedBiomes, boolean shallowUnderwater
    ) {
        this.level = level;
        this.selection = selection;
        this.min = scanMin.immutable();
        this.sizeX = scanMax.getX() - min.getX() + 1;
        this.sizeY = scanMax.getY() - min.getY() + 1;
        this.sizeZ = scanMax.getZ() - min.getZ() + 1;
        this.volume = (long) sizeX * sizeY * sizeZ;
        this.maxTorches = maxTorches;
        this.configuredSpacing = configuredSpacing;
        this.secondPassMinimumSpacing = secondPassMinimumSpacing;
        this.lightThreshold = lightThreshold;
        this.consumeTorches = consumeTorches;
        this.undergroundOnly = undergroundOnly;
        this.placementItem = placementItem;
        this.progressUpdateIntervalTicks = progressUpdateIntervalTicks;
        this.ticksUntilProgressUpdate = progressUpdateIntervalTicks;
        this.exclusions = new AreaZoneIndex(exclusions.stream()
                .filter(selection::intersects).collect(Collectors.toList()));
        this.result = new LightingTaskResult(level, playerId, selection, exclusions);
        this.slimePrevention = preventSlimes && level.getDimension().getType() == DimensionType.OVERWORLD
                ? new SlimePreventionPass(level, selection, scanMin.getY(), scanMax.getY(),
                        this.exclusions, slimePreventionItem, consumeTorches, result) : null;
        this.underwater = lightUnderwater ? new UnderwaterLightingPass(level, selection, scanMin, scanMax,
                this.exclusions, underwaterItem, underwaterExcludedBiomes, lightThreshold,
                undergroundOnly, consumeTorches, shallowUnderwater, result) : null;

        // 使用稳定种子生成伪随机遍历，使结果可复现，同时避免总从选区同一角开始。
        long seed = level.getSeed() ^ playerId.getMostSignificantBits() ^ playerId.getLeastSignificantBits()
                ^ min.asLong() ^ Long.rotateLeft(scanMax.asLong(), 23);
        this.random = new Random(seed);
        this.permutationStart = Math.floorMod(random.nextLong(), volume);
        this.permutationStep = chooseCoprimeStep(volume, random);
    }

    TickResult tick(ServerPlayer player, int scanBudget, int placeBudget) {
        if (player.getLevel() != level) {
            return finish(player, "message.autotorch.wrong_dimension", 0, 0, placed, placementName());
        }
        if (maxTorches > 0 && totalPlacedCount() >= maxTorches) {
            return finish(player, "message.autotorch.total_max_reached", 0, 0, totalPlacedCount());
        }

        int scannedThisTick = 0;
        int placedThisTick = 0;
        // 扫描量和放置量分别限流，兼顾无效位置扫描与方块更新的两类开销。
        while (scannedThisTick < scanBudget && placedThisTick < placeBudget) {
            if (slimePrevention != null && !slimePrevention.done()) {
                int remaining = maxTorches == 0 ? placeBudget - placedThisTick
                        : Math.min(placeBudget - placedThisTick, maxTorches - totalPlacedCount());
                SlimePreventionPass.Result result = slimePrevention.tick(player,
                        scanBudget - scannedThisTick, remaining);
                scannedThisTick += result.scanned();
                placedThisTick += result.placed();
                if (result.outOfItems()) {
                    return finish(player, "message.autotorch.out_of_torches", scannedThisTick, placedThisTick,
                            slimePrevention.itemName(), slimePrevention.placed());
                }
                if (maxTorches > 0 && totalPlacedCount() >= maxTorches) {
                    return finish(player, "message.autotorch.total_max_reached", scannedThisTick, placedThisTick,
                            totalPlacedCount());
                }
                continue;
            }
            if (scanIndex >= volume) {
                if (pass == 0) {
                    // 第一轮按配置间距铺设，第二轮以更小间距填补仍然无光的位置。
                    pass = 1;
                    scanIndex = 0;
                    continue;
                }
                if (underwater != null && !underwater.done()) {
                    UnderwaterLightingPass.Result result = underwater.tick(player,
                            scanBudget - scannedThisTick, placeBudget - placedThisTick);
                    scannedThisTick += result.scanned();
                    placedThisTick += result.placed();
                    if (result.outOfItems()) {
                        return finish(player, "message.autotorch.out_of_torches", scannedThisTick, placedThisTick,
                                underwater.itemName(), underwater.placed());
                    }
                    if (maxTorches > 0 && totalPlacedCount() >= maxTorches) {
                        return finish(player, "message.autotorch.total_max_reached", scannedThisTick, placedThisTick,
                                totalPlacedCount());
                    }
                    if (!underwater.done()) return new TickResult(false, scannedThisTick, placedThisTick);
                }
                return finish(player, "message.autotorch.completed", scannedThisTick, placedThisTick,
                        placed, placementName(), skippedUnloaded);
            }

            BlockPos feet = positionAt(scanIndex++);
            scannedThisTick++;
            if (!insideSelection(feet)) {
                continue;
            }
            if (!isChunkLoaded(feet)) {
                skippedUnloaded++;
                continue;
            }
            if (!isPotentialSpawnPosition(feet)) {
                continue;
            }

            BlockPos torchPos = findTorchPosition(player, feet);
            if (torchPos == null || !farEnoughFromPlaced(torchPos)) {
                continue;
            }
            if (consumeTorches && !hasTorch(player)) {
                return finish(player, "message.autotorch.out_of_torches", scannedThisTick, placedThisTick,
                        placementName(), placed);
            }
            BlockState before = level.getBlockState(torchPos);
            BlockState after = placementItem.getBlock().defaultBlockState();
            if (!level.setBlock(torchPos, after, UPDATE_ALL)) {
                continue;
            }
            result.record(torchPos, before, after, placementItem, consumeTorches,
                    pass == 0 ? "first_pass" : "second_pass");
            if (consumeTorches) {
                consumeTorch(player);
            }

            rememberPlaced(torchPos);
            placed++;
            placedThisTick++;
            if (maxTorches > 0 && totalPlacedCount() >= maxTorches) {
                return finish(player, "message.autotorch.total_max_reached", scannedThisTick, placedThisTick,
                        totalPlacedCount());
            }
        }
        return new TickResult(false, scannedThisTick, placedThisTick);
    }

    void showInitialProgress(ServerPlayer player) {
        sendProgress(player);
    }

    void tickProgress(ServerPlayer player) {
        if (--ticksUntilProgressUpdate > 0) {
            return;
        }
        ticksUntilProgressUpdate = progressUpdateIntervalTicks;
        sendProgress(player);
    }

    int progressPercent() {
        long scanned = (long) pass * volume + scanIndex + (slimePrevention == null ? 0 : slimePrevention.scanned())
                + (underwater == null ? 0 : underwater.scanned());
        return (int) Math.min(100L, scanned * 100L / totalVolume());
    }

    int placedCount() {
        return placed;
    }

    /** 任务实际放置物品的注册 ID，供状态查询在客户端按本地语言显示名称。 */
    String placementItemId() {
        return Registry.ITEM.getKey(placementItem).toString();
    }

    int slimePreventionCount() { return slimePrevention == null ? 0 : slimePrevention.placed(); }
    String slimePreventionItemId() { return slimePrevention == null ? "" : slimePrevention.itemId(); }
    int underwaterCount() { return underwater == null ? 0 : underwater.placed(); }
    String underwaterItemId() { return underwater == null ? "" : underwater.itemId(); }
    private int totalPlacedCount() { return placed + slimePreventionCount() + underwaterCount(); }
    private long totalVolume() { return volume * 2L + (slimePrevention == null ? 0 : slimePrevention.volume())
            + (underwater == null ? 0 : underwater.volume()); }

    void reportAdditionalPasses(ServerPlayer player) {
        if (slimePrevention != null) slimePrevention.report(player);
        if (underwater != null) underwater.report(player);
    }

    private void sendProgress(ServerPlayer player) {
        int percent = progressPercent();
        if (pass == 1 && scanIndex >= volume && underwater != null) {
            int filled = (int) (underwater.scanned() * PROGRESS_BAR_LENGTH / underwater.volume());
            // 原版动作栏（Fabric）会丢弃组件样式，颜色必须写进文本中的格式码。
            String bar = formattedUnderwaterProgressBar(filled);
            player.displayClientMessage(new TranslatableComponent(LightingTaskPhase.PROGRESS_KEY,
                    bar, percent, LightingTaskPhase.UNDERWATER.displayName(), totalPlacedCount()), true);
            return;
        }
        if (slimePrevention != null && !slimePrevention.done()) {
            int filled = (int) (slimePrevention.scanned() * PROGRESS_BAR_LENGTH / slimePrevention.volume());
            String bar = formattedSlimeProgressBar(filled);
            player.displayClientMessage(new TranslatableComponent(LightingTaskPhase.PROGRESS_KEY,
                    bar, percent, LightingTaskPhase.SLIME_CHUNKS.displayName(), totalPlacedCount()), true);
            return;
        }
        int passFilled = (int) Math.min(PROGRESS_BAR_LENGTH,
                scanIndex * PROGRESS_BAR_LENGTH / volume);
        String bar = formattedProgressBar(pass, passFilled);
        LightingTaskPhase phase = pass == 0 ? LightingTaskPhase.FIRST_PASS : LightingTaskPhase.SECOND_PASS;
        player.displayClientMessage(new TranslatableComponent(LightingTaskPhase.PROGRESS_KEY,
                bar, percent, phase.displayName(), totalPlacedCount()), true);
    }

    Component placementName() {
        return new ItemStack(placementItem).getHoverName();
    }

    private TickResult finish(
            ServerPlayer player,
            String messageKey,
            int scannedThisTick,
            int placedThisTick,
            Object... messageArguments
    ) {
        result.status = messageKey;
        player.displayClientMessage(new TextComponent(""), true);
        reportAdditionalPasses(player);
        player.displayClientMessage(new TranslatableComponent(messageKey, messageArguments), false);
        return new TickResult(true, scannedThisTick, placedThisTick);
    }

    private BlockPos positionAt(long index) {
        // 与总体积互质的步长会恰好访问每个位置一次，且不会额外保存打乱后的坐标表。
        long linear = (permutationStart + index * permutationStep) % volume;
        int x = (int) (linear % sizeX);
        linear /= sizeX;
        int z = (int) (linear % sizeZ);
        int y = (int) (linear / sizeZ);
        return min.offset(x, y, z);
    }

    private boolean isPotentialSpawnPosition(BlockPos feet) {
        if (isExcluded(feet) || !isAir(level, feet) || !isAir(level, feet.above())) {
            return false;
        }
        if (!level.getFluidState(feet).isEmpty()
                || level.getBrightness(LightLayer.BLOCK, feet) > lightThreshold) {
            return false;
        }
        if (undergroundOnly && level.getBrightness(LightLayer.SKY, feet) > 0) {
            return false;
        }

        BlockPos floorPos = feet.below();
        BlockState floor = level.getBlockState(floorPos);
        return Block.isFaceFull(floor.getCollisionShape(level, floorPos), Direction.UP);
    }

    /**
     * 1.15.2 的映射把 BlockState.isAir() 标为过时，但这个版本没有带参重载，
     * 只能继续调用无参形式；集中在这里抑制，避免每个调用点都带抑制注解。
     */
    @SuppressWarnings("deprecation")
    private static boolean isAir(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).isAir();
    }

    private BlockPos findTorchPosition(ServerPlayer player, BlockPos darkPosition) {
        // 优先尝试暗点脚下；失败后在附近随机寻找可放置且玩家有权限的位置。
        // 尝试次数在本次查找开始时读一次：保留运行中调速，同时避免循环条件里反复读配置。
        int maxAttempts = ServerConfig.randomPlacementAttempts();
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            int radius = attempt == 0 ? 0 : 4;
            int dx = radius == 0 ? 0 : random.nextInt(radius * 2 + 1) - radius;
            int dz = radius == 0 ? 0 : random.nextInt(radius * 2 + 1) - radius;
            int dy = radius == 0 ? 0 : random.nextInt(5) - 2;
            BlockPos candidate = darkPosition.offset(dx, dy, dz);

            if (!insideSelection(candidate) || isExcluded(candidate) || !isChunkLoaded(candidate)) {
                continue;
            }
            if (!isAir(level, candidate) || !level.getFluidState(candidate).isEmpty()) {
                continue;
            }

            BlockState torch = placementItem.getBlock().defaultBlockState();
            if (torch.canSurvive(level, candidate) && level.mayInteract(player, candidate)) {
                return candidate.immutable();
            }
        }
        return null;
    }

    private boolean insideSelection(BlockPos pos) {
        return pos.getY() >= min.getY() && pos.getY() < min.getY() + sizeY && selection.contains(pos);
    }

    private boolean isChunkLoaded(BlockPos pos) {
        return level.hasChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
    }

    private boolean isExcluded(BlockPos pos) {
        return exclusions.contains(pos);
    }

    private boolean farEnoughFromPlaced(BlockPos pos) {
        // 用配置间距划分空间桶，只需检查相邻 27 个桶即可判断最近距离。
        int cellX = Math.floorDiv(pos.getX(), configuredSpacing);
        int cellY = Math.floorDiv(pos.getY(), configuredSpacing);
        int cellZ = Math.floorDiv(pos.getZ(), configuredSpacing);
        long configuredMinimumSquared = (long) configuredSpacing * configuredSpacing;

        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    List<BlockPos> nearby = placedByCell.get(BlockPos.asLong(cellX + dx, cellY + dy, cellZ + dz));
                    if (nearby == null) {
                        continue;
                    }
                    for (BlockPos other : nearby) {
                        double distanceSquared = other.distSqr(pos);
                        if (distanceSquared >= configuredMinimumSquared) {
                            continue;
                        }
                        // 补点按已有光源的当前发光等级计算，兼容较暗光源和方块状态变化。
                        // 只查询已加载区块；世界接口同时支持 Forge/NeoForge 的动态发光扩展。
                        int spacing = pass == 0 ? configuredSpacing : AutoTorchRules.secondPassSpacing(
                                configuredSpacing, lightThreshold, secondPassMinimumSpacing,
                                isChunkLoaded(other) ? level.getLightEmission(other) : 0);
                        long minimumSquared = (long) spacing * spacing;
                        if (distanceSquared < minimumSquared) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private void rememberPlaced(BlockPos pos) {
        int cellX = Math.floorDiv(pos.getX(), configuredSpacing);
        int cellY = Math.floorDiv(pos.getY(), configuredSpacing);
        int cellZ = Math.floorDiv(pos.getZ(), configuredSpacing);
        placedByCell.computeIfAbsent(BlockPos.asLong(cellX, cellY, cellZ), ignored -> new ArrayList<>()).add(pos);
    }

    private boolean hasTorch(ServerPlayer player) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            if (player.inventory.getItem(slot).getItem() == placementItem) {
                return true;
            }
        }
        return false;
    }

    private void consumeTorch(ServerPlayer player) {
        for (int slot = 0; slot < player.inventory.getContainerSize(); slot++) {
            ItemStack stack = player.inventory.getItem(slot);
            if (stack.getItem() == placementItem) {
                stack.shrink(1);
                player.inventory.setChanged();
                return;
            }
        }
    }

    private static long chooseCoprimeStep(long modulus, Random random) {
        if (modulus == 1) {
            return 1;
        }
        long step = 1 + Math.floorMod(random.nextLong(), modulus - 1);
        while (greatestCommonDivisor(step, modulus) != 1) {
            step++;
            if (step >= modulus) {
                step = 1;
            }
        }
        return step;
    }

    private static long greatestCommonDivisor(long a, long b) {
        while (b != 0) {
            long remainder = a % b;
            a = b;
            b = remainder;
        }
        return a;
    }

    private static String progressBar(int length) {
        StringBuilder result = new StringBuilder(length);
        for (int i = 0; i < length; i++) result.append('|');
        return result.toString();
    }

    static String formattedProgressBar(int pass, int filled) {
        // 第二轮从左向右用绿色覆盖第一轮已经铺满的灰色进度条。
        ChatFormatting filledColor = pass == 0 ? ChatFormatting.GRAY : ChatFormatting.GREEN;
        ChatFormatting remainingColor = pass == 0 ? ChatFormatting.DARK_GRAY : ChatFormatting.GRAY;
        return filledColor + progressBar(filled)
                + remainingColor + progressBar(PROGRESS_BAR_LENGTH - filled)
                + ChatFormatting.RESET;
    }

    static String formattedSlimeProgressBar(int filled) {
        return ChatFormatting.LIGHT_PURPLE + progressBar(filled)
                + ChatFormatting.DARK_GRAY + progressBar(PROGRESS_BAR_LENGTH - filled)
                + ChatFormatting.RESET;
    }

    static String formattedUnderwaterProgressBar(int filled) {
        return ChatFormatting.AQUA + progressBar(filled)
                + ChatFormatting.DARK_GRAY + progressBar(PROGRESS_BAR_LENGTH - filled)
                + ChatFormatting.RESET;
    }

    static final class TickResult {
        private final boolean done;
        private final int scanned;
        private final int placed;

        TickResult(boolean done, int scanned, int placed) {
            this.done = done;
            this.scanned = scanned;
            this.placed = placed;
        }

        boolean done() { return done; }
        int scanned() { return scanned; }
        int placed() { return placed; }
    }
}
