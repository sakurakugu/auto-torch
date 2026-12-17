package com.sakurakugu.autotorch.client;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.Command;
import com.sakurakugu.autotorch.config.ConfigDefinitions;
import com.sakurakugu.autotorch.network.CancelLightingPayload;
import com.sakurakugu.autotorch.network.AreaShape;
import com.sakurakugu.autotorch.network.AreaZone;
import com.sakurakugu.autotorch.network.PlatformNetworking;
import com.sakurakugu.autotorch.network.SetSelectionToolPayload;
import com.sakurakugu.autotorch.network.StartLightingPayload;
import com.sakurakugu.autotorch.network.TaskStatusPayload;
import com.sakurakugu.autotorch.network.TaskHistoryPayload;
import com.sakurakugu.autotorch.network.TaskStatusRequestPayload;
import com.sakurakugu.autotorch.compat.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.IChatComponent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;

/** 注册只在本地执行的 Auto Torch 客户端命令。 */
public final class AutoTorchClientCommands {
    private static final CommandDispatcher<Object> DISPATCHER = new CommandDispatcher<>();
    private static final EnumChatFormatting STATUS_TITLE_COLOR = EnumChatFormatting.GOLD;
    private static final EnumChatFormatting STATUS_NEARBY_COLOR = EnumChatFormatting.GREEN;
    private static final EnumChatFormatting STATUS_OVERLAY_COLOR = EnumChatFormatting.AQUA;
    private static final EnumChatFormatting STATUS_DETAILS_COLOR = EnumChatFormatting.YELLOW;
    private static final EnumChatFormatting STATUS_JSON_COPY_COLOR = EnumChatFormatting.GREEN;
    private static final EnumChatFormatting HELP_OPTION_COLOR = EnumChatFormatting.WHITE;
    private static final EnumChatFormatting HELP_SEPARATOR_COLOR = EnumChatFormatting.AQUA;

    private AutoTorchClientCommands() {
    }

    static {
        register(DISPATCHER);
    }

    /** 旧版加载器没有客户端命令事件时，从聊天发送入口执行本地命令。 */
    public static boolean tryExecute(String message) {
        // 服务端配置命令由服务端执行：1.7.10 由 Forge 的本地命令适配器转发，这里必须放行。
        if (message.equals("/autotorch serverconfig") || message.startsWith("/autotorch serverconfig ")) {
            return false;
        }
        if (!message.equals("/autotorch") && !message.startsWith("/autotorch ")) {
            return false;
        }
        try {
            DISPATCHER.execute(message.substring(1), new Object());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException | IllegalArgumentException exception) {
            chat(new ChatComponentText(exception.getMessage()));
        }
        return true;
    }

    public static <S> void register(CommandDispatcher<S> dispatcher) {
        dispatcher.register(root());
    }

    /** 供没有客户端命令注册事件的旧版加载器查询本地补全。 */
    public static List<String> suggestions(String command) {
        return DISPATCHER.getCompletionSuggestions(DISPATCHER.parse(command, new Object())).join()
                .getList().stream()
                .map(suggestion -> suggestion.getText())
                .collect(Collectors.toList());
    }

    private static <S> LiteralArgumentBuilder<S> root() {
        return AutoTorchClientCommands.<S>literal("autotorch")
                .executes(context -> openScreen())
                .then(AutoTorchClientCommands.<S>literal("gui").executes(context -> openScreen()))
                .then(AutoTorchClientCommands.<S>literal("help").executes(context -> showHelp()))
                .then(AutoTorchClientCommands.<S>literal("status")
                        .executes(context -> showStatus())
                        .then(AutoTorchClientCommands.<S>literal("json").executes(context -> showStatusJson()))
                        // 复制入口内部使用：帮助里不列出，只由 [复制 JSON] 的点击事件触发。
                        .then(AutoTorchClientCommands.<S>literal("copyjson").executes(context -> copyStatusJson())))
                .then(AutoTorchClientCommands.<S>literal("config")
                        .then(configDefaults("defaults"))
                        .then(configDefaults("reset"))
                        .then(configGets())
                        .then(configValues()))
                .then(AutoTorchClientCommands.<S>nearby())
                .then(AutoTorchClientCommands.<S>overlay())
                .then(AutoTorchClientCommands.<S>selection())
                .then(AutoTorchClientCommands.<S>zone())
                .then(AutoTorchClientCommands.<S>task())
                // 只声明语法供补全使用，执行时由 Forge 本地命令适配器转发到服务端。
                .then(serverConfigPassthrough());
    }

    /**
     * 服务端配置命令由服务端执行，这里只保留完整语法用于本地补全。
     * 这些叶节点不能绑定客户端执行器，否则本地命令会截留原本发给服务端的命令。
     */
    private static <S> LiteralArgumentBuilder<S> serverConfigPassthrough() {
        return AutoTorchClientCommands.<S>literal("serverconfig")
                .then(AutoTorchClientCommands.<S>literal("gui"))
                .then(AutoTorchClientCommands.<S>literal("get")
                        .then(RequiredArgumentBuilder.<S, String>argument("key", StringArgumentType.word())))
                .then(AutoTorchClientCommands.<S>literal("set")
                        .then(RequiredArgumentBuilder.<S, String>argument("key", StringArgumentType.word())
                                .then(RequiredArgumentBuilder.<S, String>argument(
                                        "value", StringArgumentType.word()))))
                .then(AutoTorchClientCommands.<S>literal("defaults"));
    }

    /** defaults 保留兼容入口，reset 提供相同的单项、配置节与功能分组重置。 */
    private static <S> LiteralArgumentBuilder<S> configDefaults(String name) {
        LiteralArgumentBuilder<S> root = AutoTorchClientCommands.<S>literal(name)
                .executes(context -> resetConfigDefaults());
        ConfigDefinitions.CLIENT.stream().map(value -> value.key().split("\\.")[0]).distinct().forEach(section -> {
            LiteralArgumentBuilder<S> sectionCommand = AutoTorchClientCommands.<S>literal(section)
                    .executes(context -> {
                        ClientConfig.resetDefaults(section);
                        return feedback("command.autotorch.config_scope_reset", section);
                    });
            for (ConfigDefinitions.Value definition : ConfigDefinitions.CLIENT) {
                if (!definition.key().startsWith(section + ".")) continue;
                sectionCommand.then(AutoTorchClientCommands.<S>literal(definition.key().substring(section.length() + 1))
                        .executes(context -> {
                            ClientConfig.resetDefaults(definition);
                            return feedback("command.autotorch.config_scope_reset", definition.key());
                        }));
            }
            root.then(sectionCommand);
        });
        LiteralArgumentBuilder<S> groups = AutoTorchClientCommands.literal("group");
        for (ConfigDefinitions.ClientCategory category : ConfigDefinitions.ClientCategory.values()) {
            String group;
            switch (category) {
                case LIGHTING_TASK: group = "area"; break;
                case LIGHT_OVERLAY: group = "overlay"; break;
                default: group = "nearby"; break;
            }
            groups.then(AutoTorchClientCommands.<S>literal(group).executes(context -> {
                ClientConfig.resetDefaults(category);
                return feedback("command.autotorch.config_scope_reset", new net.minecraft.util.ChatComponentTranslation(category.titleKey()));
            }));
        }
        return root.then(groups);
    }

    /** 查询配置项当前值；查询与设置共用同一份键路径生成逻辑。 */
    private static <S> LiteralArgumentBuilder<S> configGets() {
        return configTree("get", false);
    }

    /** 逐项设置配置值；必须提供 value，查询请使用 config get。 */
    private static <S> LiteralArgumentBuilder<S> configValues() {
        return configTree("set", true);
    }

    private static <S> LiteralArgumentBuilder<S> configTree(String name, boolean writable) {
        LiteralArgumentBuilder<S> root = AutoTorchClientCommands.literal(name);
        for (ConfigDefinitions.Value definition : ConfigDefinitions.CLIENT) {
            String[] path = definition.key().split("\\.");
            String leaf = path[path.length - 1];
            LiteralArgumentBuilder<S> command = AutoTorchClientCommands.<S>literal(leaf);
            if (writable) {
                command.then(RequiredArgumentBuilder.<S, String>argument("value", StringArgumentType.greedyString())
                        .executes(context -> setConfigValue(definition,
                                StringArgumentType.getString(context, "value"))));
            } else {
                command.executes(context -> showConfigValue(definition));
            }
            if (path.length == 1) {
                root.then(command);
            } else {
                // 按点分段生成独立子命令，例如 config get lightOverlay scanBudgetPerTick。
                LiteralArgumentBuilder<S> nested = command;
                for (int index = path.length - 2; index >= 1; index--) {
                    nested = AutoTorchClientCommands.<S>literal(path[index]).then(nested);
                }
                root.then(AutoTorchClientCommands.<S>literal(path[0]).then(nested));
            }
        }
        return root;
    }

    private static int showConfigValue(ConfigDefinitions.Value definition) {
        chat(new net.minecraft.util.ChatComponentText(definition.key() + " = " + ClientConfig.get(definition)));
        return 1;
    }

    private static int setConfigValue(ConfigDefinitions.Value definition, String value) {
        try {
            ClientConfig.set(definition, value);
            chat(new net.minecraft.util.ChatComponentText(definition.key() + " = " + ClientConfig.get(definition)));
            return 1;
        } catch (IllegalArgumentException exception) {
            chat(new net.minecraft.util.ChatComponentText("Invalid value for " + definition.key() + ": " + value));
            return 0;
        }
    }

    private static <S> LiteralArgumentBuilder<S> nearby() {
        return AutoTorchClientCommands.<S>literal("nearby")
                .then(booleanLiteral("on", ClientConfig::setNearbyAutoTorchEnabled,
                        "command.autotorch.nearby", true))
                .then(booleanLiteral("off", ClientConfig::setNearbyAutoTorchEnabled,
                        "command.autotorch.nearby", false))
                .then(AutoTorchClientCommands.<S>literal("threshold")
                        .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                                .<S, Integer>argument("value", IntegerArgumentType.integer(1, 16))
                                .executes(context -> {
                                    int value = IntegerArgumentType.getInteger(context, "value");
                                    ClientConfig.setNearbyAutoTorchThreshold(value);
                                    return feedback("command.autotorch.nearby_threshold", value);
                                })))
                .then(AutoTorchClientCommands.<S>literal("skylight")
                        .then(booleanLiteral("on", ClientConfig::setIncludesSkyLight,
                                "command.autotorch.nearby_skylight", true))
                        .then(booleanLiteral("off", ClientConfig::setIncludesSkyLight,
                                "command.autotorch.nearby_skylight", false)));
    }

    private static <S> LiteralArgumentBuilder<S> overlay() {
        return AutoTorchClientCommands.<S>literal("overlay")
                .then(booleanLiteral("on", LightOverlayState::setEnabled,
                        "command.autotorch.overlay", true))
                .then(booleanLiteral("off", LightOverlayState::setEnabled,
                        "command.autotorch.overlay", false))
                .then(AutoTorchClientCommands.<S>literal("range")
                        .then(com.mojang.brigadier.builder.RequiredArgumentBuilder
                                .<S, Integer>argument("value", IntegerArgumentType.integer(1, 64))
                                .executes(context -> {
                                    int value = IntegerArgumentType.getInteger(context, "value");
                                    LightOverlayState.setHorizontalRange(value);
                                    return feedback("command.autotorch.overlay_range", value);
                                })))
                .then(AutoTorchClientCommands.<S>literal("down_range")
                        .then(RequiredArgumentBuilder
                                .<S, Integer>argument("value", IntegerArgumentType.integer(
                                        0, ConfigDefinitions.LIGHT_OVERLAY_DOWN_RANGE.maxValue()))
                                .executes(context -> setOverlayVerticalRange(true,
                                        IntegerArgumentType.getInteger(context, "value")))))
                .then(AutoTorchClientCommands.<S>literal("up_range")
                        .then(RequiredArgumentBuilder
                                .<S, Integer>argument("value", IntegerArgumentType.integer(
                                        0, ConfigDefinitions.LIGHT_OVERLAY_UP_RANGE.maxValue()))
                                .executes(context -> setOverlayVerticalRange(false,
                                        IntegerArgumentType.getInteger(context, "value")))))
                .then(AutoTorchClientCommands.<S>literal("render_through")
                        .then(booleanLiteral("on", ClientConfig::setLightOverlayRenderThrough,
                                "command.autotorch.overlay_render_through", true))
                        .then(booleanLiteral("off", ClientConfig::setLightOverlayRenderThrough,
                                "command.autotorch.overlay_render_through", false)))
                .then(AutoTorchClientCommands.<S>literal("number_rotation")
                        .then(booleanLiteral("on", ClientConfig::setRotatesLightOverlayNumbers,
                                "command.autotorch.overlay_number_rotation", true))
                        .then(booleanLiteral("off", ClientConfig::setRotatesLightOverlayNumbers,
                                "command.autotorch.overlay_number_rotation", false)))
                .then(AutoTorchClientCommands.<S>literal("mode")
                        .then(AutoTorchClientCommands.<S>literal("crosses").executes(context -> setOverlayMode(
                                LightOverlayState.DisplayMode.CROSSES)))
                        .then(AutoTorchClientCommands.<S>literal("numbers").executes(context -> setOverlayMode(
                                LightOverlayState.DisplayMode.NUMBERS)))
                        .then(AutoTorchClientCommands.<S>literal("boxed_numbers").executes(context -> setOverlayMode(
                                LightOverlayState.DisplayMode.BOXED_NUMBERS))))
                .then(AutoTorchClientCommands.<S>literal("slime_chunks")
                        .then(booleanLiteral("on", LightOverlayState::setSlimeChunkBoundariesEnabled,
                                "command.autotorch.overlay_slime_chunks", true))
                        .then(booleanLiteral("off", LightOverlayState::setSlimeChunkBoundariesEnabled,
                                "command.autotorch.overlay_slime_chunks", false)))
                .then(AutoTorchClientCommands.<S>literal("detect")
                        .then(AutoTorchClientCommands.<S>literal("slime")
                                .then(booleanLiteral("on", LightOverlayState::setSlimeDetectionEnabled,
                                        "command.autotorch.overlay_slime", true))
                                .then(booleanLiteral("off", LightOverlayState::setSlimeDetectionEnabled,
                                        "command.autotorch.overlay_slime", false)))
                        .then(AutoTorchClientCommands.<S>literal("drowned")
                                .then(booleanLiteral("on", LightOverlayState::setDrownedDetectionEnabled,
                                        "command.autotorch.overlay_drowned", true))
                                .then(booleanLiteral("off", LightOverlayState::setDrownedDetectionEnabled,
                                        "command.autotorch.overlay_drowned", false))));
    }

    private static <S> LiteralArgumentBuilder<S> selection() {
        return AutoTorchClientCommands.<S>literal("selection")
                .then(pointCommand("pos1", true))
                .then(pointCommand("pos2", false))
                .then(AutoTorchClientCommands.<S>literal("swap").executes(context -> swapSelection()))
                .then(AutoTorchClientCommands.<S>literal("clear").executes(context -> clearSelection()))
                .then(AutoTorchClientCommands.<S>literal("box")
                        .then(positionArguments("first", context -> setBox(context),
                                positionArguments("second", context -> setBox(context), null))))
                .then(AutoTorchClientCommands.<S>literal("sphere")
                        .then(positionArguments("center", context -> setSphere(context),
                                RequiredArgumentBuilder.<S, Integer>argument("radius",
                                        IntegerArgumentType.integer(0, AreaZone.MAX_SPHERE_RADIUS))
                                        .executes(context -> setSphere(context)))))
                .then(toolCommand("tool"))
                .then(toolCommand("wooden_axe"))
                .then(AutoTorchClientCommands.<S>literal("list").executes(context -> listZones()));
    }

    private static <S> LiteralArgumentBuilder<S> pointCommand(String name, boolean first) {
        return AutoTorchClientCommands.<S>literal(name)
                .executes(context -> setPoint(first, targetPosition()))
                .then(AutoTorchClientCommands.<S>literal("here")
                        .executes(context -> setPoint(first, playerPosition())))
                .then(AutoTorchClientCommands.<S>literal("target")
                        .executes(context -> setPoint(first, targetPosition())))
                .then(positionArguments("pos",
                        context -> setPoint(first, position(context, "pos")), null));
    }

    private static <S> LiteralArgumentBuilder<S> toolCommand(String name) {
        return AutoTorchClientCommands.<S>literal(name)
                .then(AutoTorchClientCommands.<S>literal("on").executes(context -> setSelectionTool(true)))
                .then(AutoTorchClientCommands.<S>literal("off").executes(context -> setSelectionTool(false)));
    }

    private static <S> LiteralArgumentBuilder<S> zone() {
        return AutoTorchClientCommands.<S>literal("zone")
                .then(AutoTorchClientCommands.<S>literal("list")
                        .executes(context -> listZones())
                        .then(RequiredArgumentBuilder.<S, Integer>argument("number", IntegerArgumentType.integer(0))
                                .executes(context -> listZone(IntegerArgumentType.getInteger(context, "number")))))
                .then(AutoTorchClientCommands.<S>literal("clear").executes(context -> clearZones()))
                .then(AutoTorchClientCommands.<S>literal("lighting")
                        .then(AutoTorchClientCommands.<S>literal("set").executes(context -> setLightingZone()))
                        .then(AutoTorchClientCommands.<S>literal("load").executes(context -> loadLightingZone()))
                        .then(AutoTorchClientCommands.<S>literal("clear").executes(context -> clearLightingZone())))
                .then(AutoTorchClientCommands.<S>literal("exclusion")
                        .then(AutoTorchClientCommands.<S>literal("add").executes(context -> addExclusion()))
                        .then(indexedZoneCommand("load", AutoTorchClientCommands::loadExclusion))
                        .then(indexedZoneCommand("replace", AutoTorchClientCommands::replaceExclusion))
                        .then(indexedZoneCommand("remove", AutoTorchClientCommands::removeExclusion))
                        .then(AutoTorchClientCommands.<S>literal("clear").executes(context -> clearExclusions())));
    }

    private static <S> LiteralArgumentBuilder<S> indexedZoneCommand(String name,
                                                                     java.util.function.IntUnaryOperator action) {
        return AutoTorchClientCommands.<S>literal(name)
                .then(RequiredArgumentBuilder.<S, Integer>argument("number", IntegerArgumentType.integer(1))
                        .executes(context -> action.applyAsInt(IntegerArgumentType.getInteger(context, "number"))));
    }

    private static <S> LiteralArgumentBuilder<S> task() {
        return AutoTorchClientCommands.<S>literal("task")
                .then(AutoTorchClientCommands.<S>literal("start").executes(context -> startTask()))
                .then(AutoTorchClientCommands.<S>literal("cancel").executes(context -> cancelTask()))
                .then(AutoTorchClientCommands.<S>literal("export").executes(context -> historyAction(true, false)))
                .then(AutoTorchClientCommands.<S>literal("undo").executes(context -> historyAction(false, true)))
                .then(AutoTorchClientCommands.<S>literal("export_undo").executes(context -> historyAction(true, true)))
                .then(AutoTorchClientCommands.<S>literal("save")
                        .then(RequiredArgumentBuilder.<S, String>argument("exportId", StringArgumentType.word())
                                .executes(context -> TaskExportClient.save(StringArgumentType.getString(context, "exportId")))))
                // 隐藏入口：只由导出成功消息里的路径点击事件触发。
                .then(AutoTorchClientCommands.<S>literal("copypath")
                        .then(RequiredArgumentBuilder.<S, String>argument("path", StringArgumentType.greedyString())
                                .executes(context -> copyExportedPath(StringArgumentType.getString(context, "path")))))
                .then(AutoTorchClientCommands.<S>literal("status").executes(context -> requestTaskStatus()));
    }

    private static int historyAction(boolean export, boolean undo) {
        PlatformNetworking.sendToServer(new TaskHistoryPayload(export, undo));
        return 1;
    }

    /** 1.7.10 没有 COPY_TO_CLIPBOARD，导出消息里的路径通过这个本地命令写入剪贴板。 */
    private static int copyExportedPath(String path) {
        GuiScreen.setClipboardString(path);
        return 1;
    }

    private static <S> RequiredArgumentBuilder<S, String> positionArguments(
            String name, Command<S> command, com.mojang.brigadier.builder.ArgumentBuilder<S, ?> next) {
        RequiredArgumentBuilder<S, String> z = RequiredArgumentBuilder
                .<S, String>argument(name + "Z", CoordinateArgumentType.INSTANCE);
        if (next == null) z.executes(command); else z.then(next);
        return RequiredArgumentBuilder
                .<S, String>argument(name + "X", CoordinateArgumentType.INSTANCE)
                .then(RequiredArgumentBuilder
                        .<S, String>argument(name + "Y", CoordinateArgumentType.INSTANCE)
                        .then(z));
    }

    private static <S> LiteralArgumentBuilder<S> booleanLiteral(String name,
                                                                Consumer<Boolean> setter,
                                                                String messageKey,
                                                                boolean value) {
        return AutoTorchClientCommands.<S>literal(name)
                .executes(context -> setBoolean(setter, messageKey, value));
    }

    private static int setBoolean(Consumer<Boolean> setter, String messageKey, boolean value) {
        setter.accept(value);
        return feedback(messageKey, state(value));
    }

    private static int resetConfigDefaults() {
        ClientConfig.resetDefaults();
        LightOverlayState.reloadConfig();
        SelectionState.reloadConfig();
        PlatformNetworking.sendToServer(new SetSelectionToolPayload(
                ClientConfig.isWoodenAxeSelectionEnabled()));
        return feedback("command.autotorch.config_defaults");
    }

    /** 设置光照显示的垂直扫描范围，并回报被上下限裁剪后的实际值。 */
    private static int setOverlayVerticalRange(boolean down, int value) {
        String key;
        int applied;
        if (down) {
            LightOverlayState.setDownRange(value);
            key = "command.autotorch.overlay_down_range";
            applied = LightOverlayState.downRange();
        } else {
            LightOverlayState.setUpRange(value);
            key = "command.autotorch.overlay_up_range";
            applied = LightOverlayState.upRange();
        }
        return feedback(key, applied);
    }

    /** 光照显示开关文本，开启透视渲染时附加对应的标记。 */
    private static IChatComponent overlayEnabledText() {
        return ClientConfig.isLightOverlayRenderThrough()
                ? new ChatComponentTranslation("command.autotorch.status.overlay_see_through",
                        state(LightOverlayState.isEnabled()))
                : state(LightOverlayState.isEnabled());
    }

    /** 光照显示样式文本，数字样式且跟随视角时附加对应的标记。 */
    private static IChatComponent overlayModeText() {
        LightOverlayState.DisplayMode mode = LightOverlayState.displayMode();
        boolean rotatesNumbers = mode != LightOverlayState.DisplayMode.CROSSES
                && ClientConfig.rotatesLightOverlayNumbers();
        return rotatesNumbers
                ? new ChatComponentTranslation("command.autotorch.status.overlay_rotate_numbers",
                        new ChatComponentTranslation(displayModeKey(mode)))
                : new ChatComponentTranslation(displayModeKey(mode));
    }

    /** 光照显示样式对应的本地化键。 */
    private static String displayModeKey(LightOverlayState.DisplayMode mode) {
        if (mode == LightOverlayState.DisplayMode.CROSSES) {
            return "command.autotorch.mode_crosses";
        }
        if (mode == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
            return "command.autotorch.mode_boxed_numbers";
        }
        return "command.autotorch.mode_numbers";
    }

    private static int setOverlayMode(LightOverlayState.DisplayMode mode) {
        LightOverlayState.setDisplayMode(mode);
        return feedback("command.autotorch.overlay_mode", new ChatComponentTranslation(displayModeKey(mode)));
    }

    private static <S> BlockPos position(CommandContext<S> context, String name) {
        Minecraft minecraft = Minecraft.getMinecraft();
        Vec3 origin = minecraft.thePlayer == null
                ? Vec3.createVectorHelper(0.0D, 0.0D, 0.0D)
                : Vec3.createVectorHelper(minecraft.thePlayer.posX, minecraft.thePlayer.posY,
                        minecraft.thePlayer.posZ);
        String[] values = {
                com.mojang.brigadier.arguments.StringArgumentType.getString(context, name + "X"),
                com.mojang.brigadier.arguments.StringArgumentType.getString(context, name + "Y"),
                com.mojang.brigadier.arguments.StringArgumentType.getString(context, name + "Z")
        };
        if (values[0].startsWith("^") && minecraft.thePlayer != null) {
            double left = localCoordinate(values[0]);
            double up = localCoordinate(values[1]);
            double forwards = localCoordinate(values[2]);
            float yaw = (minecraft.thePlayer.rotationYaw + 90.0F) * ((float) Math.PI / 180.0F);
            float pitch = -minecraft.thePlayer.rotationPitch * ((float) Math.PI / 180.0F);
            float upPitch = (-minecraft.thePlayer.rotationPitch + 90.0F) * ((float) Math.PI / 180.0F);
            Vec3 forward = Vec3.createVectorHelper(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch),
                    Math.sin(yaw) * Math.cos(pitch));
            Vec3 upVector = Vec3.createVectorHelper(Math.cos(yaw) * Math.cos(upPitch), Math.sin(upPitch),
                    Math.sin(yaw) * Math.cos(upPitch));
            Vec3 cross = forward.crossProduct(upVector);
            Vec3 leftVector = Vec3.createVectorHelper(-cross.xCoord, -cross.yCoord, -cross.zCoord);
            Vec3 eye = Vec3.createVectorHelper(minecraft.thePlayer.posX,
                    minecraft.thePlayer.posY + minecraft.thePlayer.getEyeHeight(), minecraft.thePlayer.posZ);
            Vec3 target = Vec3.createVectorHelper(
                    eye.xCoord + leftVector.xCoord * left + upVector.xCoord * up + forward.xCoord * forwards,
                    eye.yCoord + leftVector.yCoord * left + upVector.yCoord * up + forward.yCoord * forwards,
                    eye.zCoord + leftVector.zCoord * left + upVector.zCoord * up + forward.zCoord * forwards);
            return new BlockPos(MathHelper.floor_double(target.xCoord), MathHelper.floor_double(target.yCoord), MathHelper.floor_double(target.zCoord));
        }
        return new BlockPos(MathHelper.floor_double(worldCoordinate(values[0], origin.xCoord)),
                MathHelper.floor_double(worldCoordinate(values[1], origin.yCoord)),
                MathHelper.floor_double(worldCoordinate(values[2], origin.zCoord)));
    }

    private static double worldCoordinate(String value, double origin) {
        return value.startsWith("~") ? origin + localCoordinate(value) : Double.parseDouble(value);
    }

    private static double localCoordinate(String value) {
        return value.length() == 1 ? 0.0D : Double.parseDouble(value.substring(1));
    }

    private static BlockPos playerPosition() {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft.thePlayer == null ? BlockPos.ORIGIN : new BlockPos(minecraft.thePlayer);
    }

    private static BlockPos targetPosition() {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft.objectMouseOver != null
                && minecraft.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK
                ? new BlockPos(minecraft.objectMouseOver.blockX, minecraft.objectMouseOver.blockY,
                        minecraft.objectMouseOver.blockZ) : playerPosition();
    }

    private static int setPoint(boolean first, BlockPos pos) {
        if (first) SelectionState.setFirst(pos); else SelectionState.setSecond(pos);
        return feedback("command.autotorch.selection_point", first ? 1 : 2, formatPosition(pos));
    }

    private static int swapSelection() {
        SelectionState.swapPoints(playerPosition());
        return feedback("command.autotorch.selection_swapped");
    }

    private static int clearSelection() {
        SelectionState.clearDraft(playerPosition());
        return feedback("command.autotorch.selection_cleared");
    }

    private static <S> int setBox(CommandContext<S> context) {
        BlockPos first = position(context, "first");
        BlockPos second = position(context, "second");
        SelectionState.setShape(AreaShape.BOX);
        SelectionState.setFirst(first);
        SelectionState.setSecond(second);
        return feedback("command.autotorch.selection_box", formatPosition(first), formatPosition(second));
    }

    private static <S> int setSphere(CommandContext<S> context) {
        BlockPos center = position(context, "center");
        int radius = IntegerArgumentType.getInteger(context, "radius");
        SelectionState.setShape(AreaShape.SPHERE);
        SelectionState.setFirst(center);
        SelectionState.setSecond(center.add(radius, 0, 0));
        return feedback("command.autotorch.selection_sphere", formatPosition(center), radius);
    }

    private static int setSelectionTool(boolean enabled) {
        ClientConfig.setWoodenAxeSelectionEnabled(enabled);
        PlatformNetworking.sendToServer(new SetSelectionToolPayload(enabled, ClientConfig.stringValue(ConfigDefinitions.SELECTION_TOOL_ITEM)));
        return feedback("command.autotorch.selection_tool", state(enabled));
    }

    private static int listZones() {
        feedback("command.autotorch.zone_summary", SelectionState.lightingZone() == null ? 0 : 1,
                SelectionState.exclusions().size());
        if (SelectionState.lightingZone() != null) showZone(0, SelectionState.lightingZone());
        for (int i = 0; i < SelectionState.exclusions().size(); i++) {
            showZone(i + 1, SelectionState.exclusions().get(i));
        }
        return 1;
    }

    private static int listZone(int number) {
        AreaZone zone = numberedZone(number);
        if (zone == null) return feedback("command.autotorch.zone_not_found", number);
        showZone(number, zone);
        return 1;
    }

    private static AreaZone numberedZone(int number) {
        if (number == 0) return SelectionState.lightingZone();
        int index = number - 1;
        return index >= 0 && index < SelectionState.exclusions().size()
                ? SelectionState.exclusions().get(index) : null;
    }

    private static void showZone(int number, AreaZone zone) {
        feedback("command.autotorch.zone_entry", number,
                new ChatComponentTranslation(zone.shape() == AreaShape.SPHERE
                        ? "command.autotorch.shape_sphere" : "command.autotorch.shape_box"),
                formatPosition(zone.first()), formatPosition(zone.second()));
    }

    private static int clearZones() {
        SelectionState.clearZones();
        return feedback("command.autotorch.zones_cleared");
    }

    private static int setLightingZone() {
        AreaZone zone = SelectionState.draft(playerPosition());
        if (!validDraftZone(zone)) return feedback("command.autotorch.zone_out_of_range");
        SelectionState.setLightingZone(zone);
        return feedback("command.autotorch.lighting_set");
    }

    private static int loadLightingZone() {
        return SelectionState.beginEditingLightingZone()
                ? feedback("command.autotorch.lighting_loaded")
                : feedback("command.autotorch.no_lighting_zone");
    }

    private static int clearLightingZone() {
        return SelectionState.removeLightingZone()
                ? feedback("command.autotorch.lighting_cleared")
                : feedback("command.autotorch.no_lighting_zone");
    }

    private static int addExclusion() {
        AreaZone zone = SelectionState.draft(playerPosition());
        if (!validDraftZone(zone)) return feedback("command.autotorch.zone_out_of_range");
        return SelectionState.addExclusion(zone)
                ? feedback("command.autotorch.exclusion_added", SelectionState.exclusions().size())
                : feedback("command.autotorch.too_many_exclusions", ServerConfigState.maxExclusions());
    }

    private static int loadExclusion(int number) {
        return SelectionState.beginEditingExclusion(number - 1)
                ? feedback("command.autotorch.exclusion_loaded", number)
                : feedback("command.autotorch.zone_not_found", number);
    }

    private static int replaceExclusion(int number) {
        AreaZone zone = SelectionState.draft(playerPosition());
        if (!validDraftZone(zone)) return feedback("command.autotorch.zone_out_of_range");
        return SelectionState.replaceExclusion(number - 1, zone)
                ? feedback("command.autotorch.exclusion_replaced", number)
                : feedback("command.autotorch.zone_not_found", number);
    }

    private static int removeExclusion(int number) {
        return SelectionState.removeExclusion(number - 1)
                ? feedback("command.autotorch.exclusion_removed", number)
                : feedback("command.autotorch.zone_not_found", number);
    }

    private static int clearExclusions() {
        SelectionState.clearExclusions();
        return feedback("command.autotorch.exclusions_cleared");
    }

    private static boolean validDraftZone(AreaZone zone) {
        if (zone.shape() == AreaShape.SPHERE) {
            long maximum = ServerConfigState.maxSphereRadius();
            return zone.radiusSquared() > 0L && zone.radiusSquared() <= maximum * maximum;
        }
        BlockPos min = zone.min();
        BlockPos max = zone.max();
        int maximum = ServerConfigState.maxBoxAxisLength();
        return (long) max.getX() - min.getX() + 1L <= maximum
                && (long) max.getY() - min.getY() + 1L <= maximum
                && (long) max.getZ() - min.getZ() + 1L <= maximum;
    }

    private static int startTask() {
        if (!ServerConfigState.isServerAvailable()) return feedback("message.autotorch.server_required");
        AreaZone selection = SelectionState.lightingZone();
        if (selection == null) return feedback("command.autotorch.no_lighting_zone");
        if (SelectionState.drafting()) return feedback("command.autotorch.confirm_draft");
        PlatformNetworking.sendToServer(new StartLightingPayload(
                selection, effectiveDefaultMaxTorches(), effectiveDefaultMinSpacing(),
                ClientConfig.defaultTaskLightThreshold(), consumesTorches(),
                !ClientConfig.isDefaultIncludeSkyLight(),
                ClientConfig.stringValue(ConfigDefinitions.TASK_DEFAULT_PLACEMENT_ITEM),
                ClientConfig.intValue(ConfigDefinitions.TASK_PROGRESS_INTERVAL), SelectionState.exclusions(),
                ClientConfig.preventsSlimes(), ClientConfig.slimePreventionItemId(),
                ClientConfig.lightsUnderwater(), ClientConfig.underwaterItemId(), ClientConfig.underwaterExcludedBiomes(), ClientConfig.shallowUnderwater()));
        return feedback("command.autotorch.task_submitted");
    }

    private static int cancelTask() {
        if (!ServerConfigState.isServerAvailable()) return feedback("message.autotorch.server_required");
        PlatformNetworking.sendToServer(new CancelLightingPayload());
        return feedback("command.autotorch.task_cancel_requested");
    }

    private static int requestTaskStatus() {
        if (!ServerConfigState.isServerAvailable()) return feedback("message.autotorch.server_required");
        PlatformNetworking.sendToServer(new TaskStatusRequestPayload());
        return 1;
    }

    public static void receiveTaskStatus(TaskStatusPayload status) {
        if (status.running()) {
            feedback("command.autotorch.task_running", status.percent(), status.placed(),
                    placementName(status.placementItem()));
            if (!status.slimePreventionItem().isEmpty()) {
                feedback("command.autotorch.task_slime_progress", status.slimePrevented(),
                        placementName(status.slimePreventionItem()));
            }
        } else {
            feedback("command.autotorch.task_idle");
        }
    }

    /** 把服务端任务实际使用的放置物品 ID 转成客户端语言下的名称；ID 无法解析时退回配置项或 ID 原文。 */
    private static IChatComponent placementName(String itemId) {
        if (itemId == null || itemId.isEmpty()) {
            return ClientConfig.taskPlacementName();
        }
        Item item;
        try {
            // 1.7.10 没有 ForgeRegistries，统一走 compat 层的物品注册表查询。
            item = com.sakurakugu.autotorch.compat.ItemIds.resolve(itemId);
        } catch (RuntimeException exception) {
            item = null;
        }
        // 1.7.10 的 ItemStack 没有 getHoverName，物品显示名由 getDisplayName 返回字符串。
        return item == null ? new ChatComponentText(itemId)
                : new ChatComponentText(new ItemStack(item).getDisplayName());
    }

    private static int openScreen() {
        AutoTorchClient.requestOpenScreen();
        return 1;
    }

    private static int showHelp() {
        feedbackColored("command.autotorch.help.title", STATUS_TITLE_COLOR);
        helpLine(option("/autotorch [gui"), separator("|"), option("help"), separator("|"),
                option("status [json]"));
        helpLine(option("/autotorch nearby on"), separator("|"), option("off"));
        helpLine(option("/autotorch nearby threshold <1-16>"));
        helpLine(option("/autotorch nearby skylight on"), separator("|"), option("off"));
        helpLine(option("/autotorch overlay on"), separator("|"), option("off"));
        helpLine(option("/autotorch overlay range <1-64>"));
        helpLine(option("/autotorch overlay down_range <0-64>"), separator("|"), option("up_range <0-64>"));
        helpLine(option("/autotorch overlay render_through on"), separator("|"), option("off"));
        helpLine(option("/autotorch overlay number_rotation on"), separator("|"), option("off"));
        helpLine(option("/autotorch overlay mode crosses"), separator("|"), option("numbers"), separator("|"),
                option("boxed_numbers"));
        helpLine(option("/autotorch overlay detect slime"), separator("|"),
                option("drowned on"), separator("|"), option("off"));
        helpLine(option("/autotorch overlay slime_chunks on"), separator("|"), option("off"));
        helpLine(option("/autotorch selection pos1"), separator("|"), option("pos2 [here|target|<pos>]"));
        helpLine(option("/autotorch selection box <pos1> <pos2>"));
        helpLine(option("/autotorch selection sphere <center> <radius>"));
        helpLine(option("/autotorch selection swap"), separator("|"), option("clear"));
        helpLine(option("/autotorch selection tool on"), separator("|"), option("off"));
        helpLine(option("/autotorch zone list [number]"), separator("|"), option("clear"));
        helpLine(option("/autotorch zone lighting set"), separator("|"), option("load"), separator("|"), option("clear"));
        helpLine(option("/autotorch zone exclusion add"), separator("|"), option("load"), separator("|"),
                option("replace"), separator("|"), option("remove <number>"), separator("|"), option("clear"));
        helpLine(option("/autotorch task start"), separator("|"), option("cancel"), separator("|"), option("status"));
        helpLine(option("/autotorch task export"), separator("|"), option("undo"), separator("|"), option("export_undo"));
        helpLine(option("/autotorch config defaults"));
        feedbackColored("------------------------------------------------", EnumChatFormatting.WHITE);
        return 1;
    }

    private static void helpLine(IChatComponent... parts) {
        IChatComponent line = new ChatComponentText("");
        for (IChatComponent part : parts) {
            line.appendSibling(part);
        }
        chat(line);
    }

    private static IChatComponent option(String text) {
        return new ChatComponentText(text).setChatStyle(new net.minecraft.util.ChatStyle().setColor(HELP_OPTION_COLOR));
    }

    private static IChatComponent separator(String text) {
        return new ChatComponentText(text).setChatStyle(new net.minecraft.util.ChatStyle().setColor(HELP_SEPARATOR_COLOR));
    }

    private static int showStatus() {
        feedbackColored("command.autotorch.status.title", STATUS_TITLE_COLOR);
        feedbackColored("command.autotorch.status.nearby", STATUS_NEARBY_COLOR,
                state(ClientConfig.isNearbyAutoTorchEnabled()),
                ClientConfig.nearbyAutoTorchThreshold(), state(ClientConfig.includesSkyLight()));
        feedbackColored("command.autotorch.status.overlay", STATUS_OVERLAY_COLOR,
                overlayEnabledText(), LightOverlayState.horizontalRange(),
                -LightOverlayState.downRange(), LightOverlayState.upRange(),
                overlayModeText(),
                specialDetection());

        Minecraft minecraft = Minecraft.getMinecraft();
        if (minecraft.thePlayer != null) {
            AreaZone draft = SelectionState.draft(new BlockPos(minecraft.thePlayer));
            boolean sphere = draft.shape() == AreaShape.SPHERE;
            boolean consumesTorches = consumesTorches();
            int maxTorches = effectiveDefaultMaxTorches();
            feedbackColored("command.autotorch.status.selection", STATUS_DETAILS_COLOR,
                    new ChatComponentTranslation(sphere
                            ? "command.autotorch.shape_sphere" : "command.autotorch.shape_box"),
                    new ChatComponentTranslation(sphere
                            ? "command.autotorch.point1_c" : "command.autotorch.point1_a"),
                    formatPosition(draft.first()),
                    new ChatComponentTranslation(sphere
                            ? "command.autotorch.point2_r" : "command.autotorch.point2_b"),
                    formatPosition(draft.second()),
                    SelectionState.lightingZone() == null ? 0 : 1, SelectionState.exclusions().size());
            feedbackColored("command.autotorch.status.task", STATUS_DETAILS_COLOR,
                    state(ClientConfig.isWoodenAxeSelectionEnabled()), state(consumesTorches),
                    maxTorches == 0 ? new ChatComponentTranslation("command.autotorch.unlimited") : maxTorches,
                    effectiveDefaultMinSpacing(), ClientConfig.defaultTaskLightThreshold(),
                    state(ClientConfig.includesSkyLight()),
                    new ChatComponentTranslation(sphere
                            ? "command.autotorch.shape_sphere" : "command.autotorch.shape_box"),
                    state(LightOverlayState.isEnabled()),
                    new ChatComponentTranslation(displayModeKey(LightOverlayState.displayMode())),
                    ClientConfig.taskPlacementName());
        }
        feedbackColored("------------------------------------------------", EnumChatFormatting.WHITE);
        return 1;
    }

    private static int effectiveDefaultMaxTorches() {
        return ClientStatusJson.effectiveDefaultMaxTorches();
    }

    private static int effectiveDefaultMinSpacing() {
        return ClientStatusJson.effectiveDefaultMinSpacing();
    }

    /** 把当前全部状态以单行 JSON 输出，并在下一行给出点击复制的入口。 */
    private static int showStatusJson() {
        String json = ClientStatusJson.build(consumesTorches(), playerPositionOrNull());
        chat(new ChatComponentText(json));
        // 1.7.10 没有 COPY_TO_CLIPBOARD，点击改为执行本地命令，由 copyjson 写入剪贴板。
        chat(new ChatComponentTranslation("command.autotorch.status.json_copy")
                .setChatStyle(new ChatStyle()
                        .setColor(STATUS_JSON_COPY_COLOR)
                        .setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/autotorch status copyjson"))
                        .setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                new ChatComponentTranslation(
                                        "command.autotorch.status.json_copy_hover")))));
        return 1;
    }

    /** 把当前状态写入系统剪贴板，供复制入口的点击命令调用。 */
    private static int copyStatusJson() {
        GuiScreen.setClipboardString(ClientStatusJson.build(consumesTorches(), playerPositionOrNull()));
        return 1;
    }

    /** 本次任务是否消耗背包火把：创造模式跟随客户端配置，生存模式单人跟随客户端、联机跟随服务端。 */
    private static boolean consumesTorches() {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft.thePlayer != null && minecraft.thePlayer.capabilities.isCreativeMode
                ? ClientConfig.creativeConsumesTorches()
                : (minecraft.isIntegratedServerRunning() ? ClientConfig.survivalConsumesTorches()
                        : ServerConfigState.survivalConsumesTorches());
    }

    private static BlockPos playerPositionOrNull() {
        Minecraft minecraft = Minecraft.getMinecraft();
        return minecraft.thePlayer == null ? null : new BlockPos(minecraft.thePlayer);
    }

    private static IChatComponent specialDetection() {
        boolean slime = LightOverlayState.isSlimeDetectionEnabled();
        boolean drowned = LightOverlayState.isDrownedDetectionEnabled();
        String key = slime
                ? (drowned ? "command.autotorch.special.both" : "command.autotorch.special.slime")
                : (drowned ? "command.autotorch.special.drowned" : "command.autotorch.special.none");
        return new ChatComponentTranslation(key);
    }

    private static String formatPosition(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private static IChatComponent state(boolean enabled) {
        return new ChatComponentTranslation(enabled ? "command.autotorch.on" : "command.autotorch.off");
    }

    private static int feedback(String key, Object... arguments) {
        chat(new ChatComponentTranslation(key, arguments));
        return 1;
    }

    private static int feedbackColored(String key, EnumChatFormatting color, Object... arguments) {
        chat(new ChatComponentTranslation(key, arguments)
                .setChatStyle(new net.minecraft.util.ChatStyle().setColor(color)));
        return 1;
    }

    private static void chat(IChatComponent message) {
        if (Minecraft.getMinecraft().thePlayer != null) {
            Minecraft.getMinecraft().thePlayer.addChatMessage(message);
        }
    }

    private static <S> LiteralArgumentBuilder<S> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    /** Brigadier 的 word 参数不接受 ~ 和 ^，旧版坐标需要读取到下一个空格。 */
    private static final class CoordinateArgumentType implements ArgumentType<String> {
        private static final CoordinateArgumentType INSTANCE = new CoordinateArgumentType();

        @Override
        public String parse(StringReader reader) {
            int start = reader.getCursor();
            while (reader.canRead() && reader.peek() != ' ') reader.skip();
            if (reader.getCursor() == start) throw new IllegalArgumentException("Missing coordinate");
            return reader.getString().substring(start, reader.getCursor());
        }
    }
}
