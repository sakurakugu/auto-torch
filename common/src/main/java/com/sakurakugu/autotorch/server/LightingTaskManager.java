package com.sakurakugu.autotorch.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import com.sakurakugu.autotorch.AutoTorchRules;
import com.sakurakugu.autotorch.SlimeSpawnRules;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.StartLightingPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.S02PacketChat;
import net.minecraft.server.MinecraftServer;

/** 按玩家管理照明任务，并在每个服务端刻推进任务。 */
public final class LightingTaskManager {
    private static final Map<UUID, LightingTask> TASKS = new HashMap<>();
    private static int roundRobinStart;
    private static MinecraftServer currentServer;

    private LightingTaskManager() {
    }

    static void sendSystemMessage(EntityPlayerMP player, IChatComponent message) {
        sendSystemMessage(player, message, false);
    }

    static void sendSystemMessage(EntityPlayerMP player, IChatComponent message, boolean overlay) {
        player.playerNetServerHandler.sendPacket(new S02PacketChat(message, !overlay));
    }

    public static void start(EntityPlayerMP player, StartLightingPayload payload) {
        bind(player.mcServer);
        if (LightingTaskHistory.undoing(player.getUniqueID())) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.history_busy"));
            return;
        }
        // 网络载荷不可信，所有会影响扫描范围和资源消耗的参数都在服务端校验。
        if (!ServerConfig.lightingTaskEnabled()) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.server_disabled"));
            return;
        }
        if (!player.capabilities.allowEdit) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.no_build_permission"));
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
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.area_too_large",
                    ServerConfig.maxBoxAxisLength(), ServerConfig.maxSphereRadius()));
            return;
        }
        int scanMinY = Math.max(min.getY(), 0);
        int scanMaxY = Math.min(max.getY(), player.getServerForPlayer().getHeight() - 1);
        if (scanMinY > scanMaxY) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.outside_world"));
            return;
        }
        BlockPos scanMin = new BlockPos(min.getX(), scanMinY, min.getZ());
        BlockPos scanMax = new BlockPos(max.getX(), scanMaxY, max.getZ());
        if (!isValidWorldPosition(scanMin) || !isValidWorldPosition(scanMax)) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.outside_world"));
            return;
        }
        long scanVolume = sizeX * ((long) scanMaxY - scanMinY + 1L) * sizeZ;

        if (payload.maxTorches() < 0
                || payload.maxTorches() > ServerConfig.maxTorchesPerTask()
                || (payload.maxTorches() == 0 && !ServerConfig.allowsUnlimitedTorches())) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        // 服务端间距下限只在此读取一次：既用于校验，也作为本任务第二轮补点的下限快照。
        int secondPassMinimumSpacing = ServerConfig.minSpacing();
        if (payload.minSpacing() < secondPassMinimumSpacing
                || payload.minSpacing() > ServerConfig.maxSpacing()) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        if (payload.lightThreshold() < ConfigDefinitions.TASK_DEFAULT_LIGHT_THRESHOLD.minValue()
                || payload.lightThreshold() > ConfigDefinitions.TASK_DEFAULT_LIGHT_THRESHOLD.maxValue()) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        if (payload.exclusions().size() > ServerConfig.maxExclusions()
                || payload.exclusions().stream().anyMatch(zone -> !isValidZone(zone))) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        net.minecraft.item.ItemBlock placementItem = resolveBlockItem(payload.placementItem());
        if (placementItem == null || !ConfigDefinitions.TASK_PROGRESS_INTERVAL.accepts(payload.progressIntervalTicks())) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        // 防生成材料必须是能真正阻止史莱姆生成的方块物品，否则整份载荷无效。
        net.minecraft.item.ItemBlock slimeItem = resolveBlockItem(payload.slimePreventionItem());
        net.minecraft.item.ItemBlock underwaterItem = resolveBlockItem(payload.underwaterItem());
        if (payload.lightUnderwater() && (underwaterItem == null
                || !com.sakurakugu.autotorch.UnderwaterLightingRules.supports(underwaterItem))) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_underwater_material.1.7.10"));
            return;
        }
        if (payload.underwaterExcludedBiomes().size() > com.sakurakugu.autotorch.UnderwaterLightingRules.MAX_EXCLUDED_BIOMES
                || payload.underwaterExcludedBiomes().stream().anyMatch(id -> !com.sakurakugu.autotorch.UnderwaterLightingRules.validBiomeId(id))) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_settings"));
            return;
        }
        if (payload.preventSlimes()
                && (slimeItem == null || !SlimeSpawnRules.supportsPrevention(slimeItem))) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.invalid_slime_material"));
            return;
        }
        if (!TASKS.containsKey(player.getUniqueID()) && TASKS.size() >= ServerConfig.maxConcurrentTasks()) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.server_busy"));
            return;
        }

        int maxTorches = payload.maxTorches();
        int minSpacing = payload.minSpacing();
        int lightThreshold = payload.lightThreshold();
        boolean consumeTorches = AutoTorchRules.consumesInventoryTorches(
                player.capabilities.isCreativeMode, payload.consumeTorches(), ServerConfig.survivalConsumesTorches(),
                player.mcServer.isSinglePlayer()
                        && Objects.equals(player.mcServer.getServerOwner(),
                        player.getGameProfile().getName()));

        LightingTask task = new LightingTask(
                player.getServerForPlayer(), selection, scanMin, scanMax, maxTorches, minSpacing, secondPassMinimumSpacing,
                lightThreshold,
                consumeTorches, payload.undergroundOnly(), placementItem, payload.progressIntervalTicks(),
                payload.exclusions(), player.getUniqueID(), payload.preventSlimes(), slimeItem,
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
        LightingTask replaced = TASKS.put(player.getUniqueID(), task);
        if (replaced != null) {
            LightingTaskHistory.remember(player.mcServer, player.getUniqueID(), replaced.result, "replaced");
            replaced.reportAdditionalPasses(player);
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.task_replaced",
                    replaced.placedCount(), replaced.placementName()));
        }
        sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.started", scanVolume));
        // 1.7.10 的发光值由方块决定，没有状态区分，直接取放置方块的发光等级。
        int lightEmission = placementItem.field_150939_a.getLightValue();
        if (!AutoTorchRules.canLightSourceMeetThreshold(lightThreshold, lightEmission)) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.light_threshold_unreachable",
                    lightThreshold, placementName(placementItem), lightEmission));
        } else if (secondPassMinimumSpacing > AutoTorchRules.maxSafeSecondPassSpacing(lightThreshold, lightEmission)) {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.second_pass_spacing_limited",
                    secondPassMinimumSpacing, lightThreshold));
        }
        task.showInitialProgress(player);
    }

    /** 放置物品的名称组件；1.7.10 没有可在客户端解析的物品名组件，改用未本地化名的 .name 键。 */
    private static IChatComponent placementName(net.minecraft.item.Item item) {
        return new ChatComponentTranslation(item.getUnlocalizedName() + ".name");
    }

    private static net.minecraft.item.ItemBlock resolveBlockItem(String id) {
        try {
            // 1.7.10 没有 Item.getByNameOrId，用物品注册表解析。
            net.minecraft.item.Item item = com.sakurakugu.autotorch.compat.ItemIds.resolve(id);
            return item instanceof net.minecraft.item.ItemBlock ? (net.minecraft.item.ItemBlock) item : null;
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

    private static boolean isValidWorldPosition(BlockPos pos) {
        return pos.getX() >= -30000000 && pos.getX() < 30000000
                && pos.getZ() >= -30000000 && pos.getZ() < 30000000
                && pos.getY() >= 0 && pos.getY() < 256;
    }

    public static void cancel(EntityPlayerMP player) {
        bind(player.mcServer);
        // 先取出任务再移除：取消消息里要带上本次已经放置的数量，避免进度条被清空后数量也一起丢失。
        LightingTask task = TASKS.remove(player.getUniqueID());
        if (task != null) {
            LightingTaskHistory.remember(player.mcServer, player.getUniqueID(), task.result, "cancelled");
            task.reportAdditionalPasses(player);
            sendSystemMessage(player, new ChatComponentText(""), true);
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.cancelled",
                    task.placedCount(), task.placementName()));
        } else {
            sendSystemMessage(player, new ChatComponentTranslation("message.autotorch.no_task"));
        }
    }

    public static TaskStatusPayload status(EntityPlayerMP player) {
        bind(player.mcServer);
        LightingTask task = TASKS.get(player.getUniqueID());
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
                    EntityPlayerMP player = findPlayer(server, entry.getKey());
                    if (player == null) {
                        continue;
                    }
                    LightingTask task = entry.getValue();
                    task.reportAdditionalPasses(player);
                    sendSystemMessage(player, new ChatComponentText(""), true);
                    sendSystemMessage(player, new ChatComponentTranslation(
                            "message.autotorch.server_disabled_task_stopped",
                            task.placedCount(), task.placementName()));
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
            EntityPlayerMP player = findPlayer(server, playerId);
            if (task != null && player != null) {
                task.tickProgress(player);
            }
        }

        for (int offset = 0; offset < taskCount && scanRemaining > 0 && placeRemaining > 0; offset++) {
            UUID playerId = players.get((roundRobinStart + offset) % taskCount);
            LightingTask task = TASKS.get(playerId);
            EntityPlayerMP player = findPlayer(server, playerId);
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

    public static void history(EntityPlayerMP player, boolean export, boolean undo) {
        bind(player.mcServer);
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

    static EntityPlayerMP findPlayer(MinecraftServer server, UUID playerId) {
        for (Object entry : server.getConfigurationManager().playerEntityList) {
            EntityPlayerMP player = (EntityPlayerMP) entry;
            if (playerId.equals(player.getUniqueID())) return player;
        }
        return null;
    }

}
