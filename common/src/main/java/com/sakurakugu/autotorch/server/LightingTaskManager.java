package com.sakurakugu.autotorch.server;

import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.sakurakugu.autotorch.AutoTorchRules;
import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.UnderwaterLightingRules;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.StartLightingPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/** 按玩家管理照明任务，并在每个服务端刻推进任务。 */
public final class LightingTaskManager {
    private static final Map<UUID, LightingTask> TASKS = new HashMap<>();
    private static int roundRobinStart;
    private static MinecraftServer currentServer;

    private LightingTaskManager() {
    }

    public static void start(ServerPlayer player, StartLightingPayload payload) {
        bind(player.getLevel().getServer());
        if (LightingTaskHistory.undoing(player.getUUID())) {
            player.displayClientMessage(new TranslatableComponent("message.autotorch.history_busy"), false);
            return;
        }
        // 网络载荷不可信，所有会影响扫描范围和资源消耗的参数都在服务端校验。
        if (!ServerConfig.lightingTaskEnabled()) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.server_disabled"), false);
            return;
        }
        if (!player.mayBuild()) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.no_build_permission"), false);
            return;
        }

        AreaZone selection = payload.selection();
        BlockPos min = selection.min();
        BlockPos max = selection.max();

        long sizeX = (long) max.getX() - min.getX() + 1L;
        long sizeY = (long) max.getY() - min.getY() + 1L;
        long sizeZ = (long) max.getZ() - min.getZ() + 1L;
        long volume = sizeX * sizeY * sizeZ;
        int maxSelectionBoundAxis = Math.max(
                ServerConfig.maxBoxAxisLength(), ServerConfig.maxSphereRadius() * 2 + 1);
        long maxSelectionBoundVolume = (long) maxSelectionBoundAxis
                * maxSelectionBoundAxis * maxSelectionBoundAxis;

        if (!isValidZone(selection) || sizeX > maxSelectionBoundAxis || sizeY > maxSelectionBoundAxis
                || sizeZ > maxSelectionBoundAxis || volume > maxSelectionBoundVolume) {
            player.displayClientMessage(new TranslatableComponent("message.autotorch.area_too_large",
                    ServerConfig.maxBoxAxisLength(), ServerConfig.maxSphereRadius()), false);
            return;
        }
        int scanMinY = Math.max(min.getY(), 0);
        int scanMaxY = Math.min(max.getY(), player.getLevel().getMaxBuildHeight() - 1);
        if (scanMinY > scanMaxY) {
            player.displayClientMessage(new TranslatableComponent("message.autotorch.outside_world"), false);
            return;
        }
        BlockPos scanMin = new BlockPos(min.getX(), scanMinY, min.getZ());
        BlockPos scanMax = new BlockPos(max.getX(), scanMaxY, max.getZ());
        if (!Level.isInWorldBounds(scanMin) || !Level.isInWorldBounds(scanMax)) {
            player.displayClientMessage(new TranslatableComponent("message.autotorch.outside_world"), false);
            return;
        }
        long scanVolume = sizeX * ((long) scanMaxY - scanMinY + 1L) * sizeZ;

        if (payload.maxTorches() < 0
                || payload.maxTorches() > ServerConfig.maxTorchesPerTask()
                || (payload.maxTorches() == 0 && !ServerConfig.allowsUnlimitedTorches())) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        // 服务端间距下限只在此读取一次：既用于校验，也作为本任务第二轮补点的下限快照。
        int secondPassMinimumSpacing = ServerConfig.minSpacing();
        if (payload.minSpacing() < secondPassMinimumSpacing
                || payload.minSpacing() > ServerConfig.maxSpacing()) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        if (payload.lightThreshold() < ConfigDefinitions.TASK_DEFAULT_LIGHT_THRESHOLD.minValue()
                || payload.lightThreshold() > ConfigDefinitions.TASK_DEFAULT_LIGHT_THRESHOLD.maxValue()) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        if (payload.exclusions().size() > ServerConfig.maxExclusions()
                || payload.exclusions().stream().anyMatch(zone -> !isValidZone(zone))) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        BlockItem placementItem = resolveBlockItem(payload.placementItem());
        if (placementItem == null) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        // 防生成材料必须真的阻止史莱姆生成，否则任务会在扫描后大量漏放。
        BlockItem slimeItem = resolveBlockItem(payload.slimePreventionItem());
        BlockItem underwaterItem = resolveBlockItem(payload.underwaterItem());
        if (payload.lightUnderwater() && (underwaterItem == null || !UnderwaterLightingRules.supports(underwaterItem))) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_underwater_material.1.14.4-1.8.9"), false);
            return;
        }
        if (payload.underwaterExcludedBiomes().size() > UnderwaterLightingRules.MAX_EXCLUDED_BIOMES
                || payload.underwaterExcludedBiomes().stream().anyMatch(id -> id.length() > 256 || ResourceLocation.tryParse(id) == null)) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        if (payload.preventSlimes() && (slimeItem == null || !SlimeSpawnRules.supportsPrevention(slimeItem))) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent(
                    "message.autotorch.invalid_slime_material"), false);
            return;
        }
        if (payload.progressIntervalTicks() < ConfigDefinitions.TASK_PROGRESS_INTERVAL.minValue()
                || payload.progressIntervalTicks() > ConfigDefinitions.TASK_PROGRESS_INTERVAL.maxValue()
                || !ConfigDefinitions.TASK_PROGRESS_INTERVAL.accepts(payload.progressIntervalTicks())) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.invalid_settings"), false);
            return;
        }
        if (!TASKS.containsKey(player.getUUID()) && TASKS.size() >= ServerConfig.maxConcurrentTasks()) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.server_busy"), false);
            return;
        }

        int maxTorches = payload.maxTorches();
        int minSpacing = payload.minSpacing();
        int lightThreshold = payload.lightThreshold();
        boolean consumeTorches = AutoTorchRules.consumesInventoryTorches(
                player.isCreative(), payload.consumeTorches(), ServerConfig.survivalConsumesTorches(),
                player.getLevel().getServer().isSingleplayerOwner(player.getGameProfile()));

        LightingTask task = new LightingTask(
                player.getLevel(), selection, scanMin, scanMax, maxTorches, minSpacing, secondPassMinimumSpacing,
                lightThreshold,
                consumeTorches, payload.undergroundOnly(),
                placementItem,
                payload.progressIntervalTicks(),
                payload.exclusions(), player.getUUID(), payload.preventSlimes(), slimeItem,
                payload.lightUnderwater(), underwaterItem, payload.underwaterExcludedBiomes(), payload.shallowUnderwater()
        );
        com.google.gson.JsonObject settings = new com.google.gson.JsonObject();
        settings.addProperty("maxBlocks", maxTorches);
        settings.addProperty("minSpacing", minSpacing);
        settings.addProperty("secondPassMinimumSpacing", secondPassMinimumSpacing);
        settings.addProperty("lightThreshold", lightThreshold);
        settings.addProperty("consumeMaterials", consumeTorches);
        settings.addProperty("undergroundOnly", payload.undergroundOnly());
        settings.addProperty("placementItem", payload.placementItem());
        settings.addProperty("preventSlimes", payload.preventSlimes());
        settings.addProperty("slimePreventionItem", payload.slimePreventionItem());
        settings.addProperty("lightUnderwater", payload.lightUnderwater());
        settings.addProperty("underwaterItem", payload.underwaterItem());
        settings.add("underwaterExcludedBiomes", LightingTaskResult.GSON.toJsonTree(payload.underwaterExcludedBiomes()));
        // 上游新增的浅水补光开关也要写入导出设置，避免合并后记录缺少这一项。
        settings.addProperty("shallowUnderwater", payload.shallowUnderwater());
        task.result.metadata.add("settings", settings);
        // 同一玩家只保留一个任务，新任务会替换尚未完成的旧任务。替换发生在新任务通过全部校验之后，
        // 因此这里只需在 put 返回值非空时提示旧任务的放置数量，避免旧任务数据静默丢失。
        LightingTask replaced = TASKS.put(player.getUUID(), task);
        if (replaced != null) {
            LightingTaskHistory.remember(player.getLevel().getServer(), player.getUUID(), replaced.result, "replaced");
            replaced.reportAdditionalPasses(player);
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent(
                    "message.autotorch.task_replaced", replaced.placedCount(), replaced.placementName()), false);
        }
        player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.started", scanVolume), false);
        // 先取放置方块默认状态的发光等级，用于判断目标亮度是否可达与第二轮补点间距。
        int lightEmission = placementItem.getBlock().defaultBlockState().getLightEmission();
        if (!AutoTorchRules.canLightSourceMeetThreshold(lightThreshold, lightEmission)) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.light_threshold_unreachable",
                    lightThreshold, new ItemStack(placementItem).getHoverName(), lightEmission), false);
        } else if (secondPassMinimumSpacing > AutoTorchRules.maxSafeSecondPassSpacing(lightThreshold, lightEmission)) {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.second_pass_spacing_limited",
                    secondPassMinimumSpacing, lightThreshold), false);
        }
        task.showInitialProgress(player);
    }

    private static BlockItem resolveBlockItem(String id) {
        try {
            ResourceLocation resourceId = ResourceLocation.tryParse(id);
            net.minecraft.world.item.Item item = resourceId == null ? null : Registry.ITEM.getOptional(resourceId).orElse(null);
            return item instanceof BlockItem ? ((BlockItem) item) : null;
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static boolean isValidZone(AreaZone zone) {
        if (zone.shape() == AreaShape.SPHERE) {
            long maxRadiusSquared = (long) ServerConfig.maxSphereRadius() * ServerConfig.maxSphereRadius();
            return zone.radiusSquared() <= maxRadiusSquared;
        }
        BlockPos min = zone.min();
        BlockPos max = zone.max();
        int maxAxisLength = ServerConfig.maxBoxAxisLength();
        return (long) max.getX() - min.getX() + 1L <= maxAxisLength
                && (long) max.getY() - min.getY() + 1L <= maxAxisLength
                && (long) max.getZ() - min.getZ() + 1L <= maxAxisLength;
    }

    public static void cancel(ServerPlayer player) {
        bind(player.getLevel().getServer());
        // 先取出任务再移除：取消消息里要带上本次已经放置的数量，避免进度条被清空后数量也一起丢失。
        LightingTask task = TASKS.remove(player.getUUID());
        if (task != null) {
            LightingTaskHistory.remember(player.getLevel().getServer(), player.getUUID(), task.result, "cancelled");
            task.reportAdditionalPasses(player);
            player.displayClientMessage(new net.minecraft.network.chat.TextComponent(""), true);
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.cancelled",
                    task.placedCount(), task.placementName()), false);
        } else {
            player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent("message.autotorch.no_task"), false);
        }
    }

    public static TaskStatusPayload status(ServerPlayer player) {
        bind(player.getLevel().getServer());
        LightingTask task = TASKS.get(player.getUUID());
        return task == null
                ? new TaskStatusPayload(false, 0, 0, "", 0, "", 0, "")
                : new TaskStatusPayload(true, task.progressPercent(), task.placedCount(), task.placementItemId(),
                        task.slimePreventionCount(), task.slimePreventionItemId(), task.underwaterCount(), task.underwaterItemId());
    }

    public static void onServerTick(MinecraftServer server) {
        bind(server);
        int undoWork = LightingTaskHistory.tick(server);
        if (!ServerConfig.lightingTaskEnabled()) {
            if (!TASKS.isEmpty()) {
                // 关闭功能会终止全部任务，和主动取消一样在聊天栏告知每个玩家已经放置的数量并清空进度条。
                for (Map.Entry<UUID, LightingTask> entry : TASKS.entrySet()) {
                    LightingTaskHistory.remember(server, entry.getKey(), entry.getValue().result, "disabled");
                    ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                    if (player == null) {
                        continue;
                    }
                    LightingTask task = entry.getValue();
                    task.reportAdditionalPasses(player);
                    player.displayClientMessage(new net.minecraft.network.chat.TextComponent(""), true);
                    player.displayClientMessage(new net.minecraft.network.chat.TranslatableComponent(
                            "message.autotorch.server_disabled_task_stopped",
                            task.placedCount(), task.placementName()), false);
                }
                TASKS.clear();
                roundRobinStart = 0;
            }
            return;
        }
        if (TASKS.isEmpty()) {
            roundRobinStart = 0;
            return;
        }

        List<UUID> players = new ArrayList<>(TASKS.keySet());
        int taskCount = players.size();
        int scanRemaining = ServerConfig.globalScanBudgetPerTick() - undoWork;
        int placeRemaining = ServerConfig.globalPlaceBudgetPerTick() - undoWork;
        List<UUID> completed = new ArrayList<>();

        for (UUID playerId : players) {
            LightingTask task = TASKS.get(playerId);
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (task != null && player != null) {
                task.tickProgress(player);
            }
        }

        for (int offset = 0; offset < taskCount && scanRemaining > 0 && placeRemaining > 0; offset++) {
            UUID playerId = players.get((roundRobinStart + offset) % taskCount);
            LightingTask task = TASKS.get(playerId);
            ServerPlayer player = server.getPlayerList().getPlayer(playerId);
            if (task == null || player == null) {
                completed.add(playerId);
                continue;
            }

            int tasksRemaining = taskCount - offset;
            int scanBudget = Math.min(ServerConfig.scanBudgetPerTaskTick(),
                    AutoTorchRules.divideRoundUp(scanRemaining, tasksRemaining));
            int placeBudget = Math.min(ServerConfig.placeBudgetPerTaskTick(),
                    AutoTorchRules.divideRoundUp(placeRemaining, tasksRemaining));
            LightingTask.TickResult result = task.tick(player, scanBudget, placeBudget);
            scanRemaining -= result.scanned();
            placeRemaining -= result.placed();
            if (result.done()) {
                completed.add(playerId);
            }
        }
        for (UUID playerId : completed) {
            LightingTask task = TASKS.remove(playerId);
            if (task != null) LightingTaskHistory.remember(server, playerId, task.result,
                    task.result.status.equals("running") ? "disconnected" : task.result.status);
        }
        roundRobinStart = (roundRobinStart + 1) % Math.max(1, taskCount);
    }

    public static void history(ServerPlayer player, boolean export, boolean undo) {
        bind(player.getLevel().getServer());
        LightingTaskHistory.action(player, export, undo);
    }

    private static void bind(MinecraftServer server) {
        if (currentServer == server) return;
        TASKS.clear();
        roundRobinStart = 0;
        currentServer = server;
        LightingTaskHistory.bind(server);
    }

    public static void stop(MinecraftServer server) {
        for (Map.Entry<UUID, LightingTask> entry : TASKS.entrySet()) {
            LightingTaskHistory.remember(server, entry.getKey(), entry.getValue().result, "server_stopped");
        }
        TASKS.clear();
        LightingTaskHistory.stop(server);
    }

}
