package com.sakurakugu.autotorch.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.sakurakugu.autotorch.client.AutoTorchRenderTypes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/** 在可生成怪物的地面上，将缓存的光照等级绘制为经过深度测试的交叉标记或纹理数字。 */
public final class LightOverlayRenderer {
    private static final Identifier NUMBER_TEXTURE =
            Identifier.fromNamespaceAndPath("autotorch", "textures/misc/light_level_numbers_large.png");
    private static final Identifier MEDIUM_NUMBER_TEXTURE =
            Identifier.fromNamespaceAndPath("autotorch", "textures/misc/light_level_numbers_medium.png");
    private static final int FULL_BRIGHT_LIGHT = 0xF0;
    private static final float CROSS_LINE_WIDTH = 2.5F;
    private static final float LINE_WIDTH_REFERENCE_DISTANCE = 8.0F;
    private static final double LINE_WIDTH_REFERENCE_DISTANCE_SQUARED =
            LINE_WIDTH_REFERENCE_DISTANCE * LINE_WIDTH_REFERENCE_DISTANCE;
    private static final double SURFACE_OFFSET = 0.0125D;
    private static final double CROSS_MARGIN = 0.14D;
    // 图集中的字形已在 64x64 单元格内居中。
    private static final double NUMBER_OFFSET_X = 0.0D;
    private static final double NUMBER_OFFSET_Z = 0.25D;
    private static final double BOXED_NUMBER_OFFSET_Z = 0.0D;
    private static final double NUMBER_MARGIN = 0.1D;
    private static final double NUMBER_SIZE = 1.0D;
    private static final float NUMBER_TEXTURE_CELL_SIZE = 0.25F;
    private static final List<LightOverlayState.MarkerColumn> NO_COLUMNS = List.of();
    private static Map<Long, ColumnRenderData> columnGeometry = Map.of();
    private static Map<Long, ColumnRenderData> drownedGeometry = Map.of();
    private static volatile RenderData renderData;
    private static volatile RenderData drownedRenderData;
    // 记录几何缓存对应的配置快照，配置变化时丢弃缓存以便按新颜色和线宽重建。
    private static ClientConfigSnapshot geometryConfig;
    private static final RenderType SEE_THROUGH_LINES = AutoTorchRenderTypes.seeThroughLines();
    private static volatile List<SlimeChunkOverlay.Boundary> slimeChunkBoundaries = List.of();

    private LightOverlayRenderer() {
    }

    public static void extract() {
        // 边框独立于风险标记，空地面或铺设完成后也需要发布。
        slimeChunkBoundaries = LightOverlayState.isEnabled()
                ? LightOverlayState.slimeChunkBoundaries() : List.of();
        ClientConfigSnapshot config = ClientConfig.snapshot();
        boolean configChanged = geometryConfig != config;
        geometryConfig = config;
        if (configChanged) {
            columnGeometry = Map.of();
            drownedGeometry = Map.of();
            // 26.1.2 的溺尸几何使用独立缓存，配置变化时一并丢弃已发布结果以便重建。
            drownedRenderData = null;
        }

        List<LightOverlayState.MarkerColumn> columns = LightOverlayState.isEnabled()
                ? LightOverlayState.markerColumns() : NO_COLUMNS;
        LightOverlayState.DisplayMode displayMode = LightOverlayState.displayMode();
        RenderData current = renderData;
        // 状态发布新的不可变列列表，因此列表身份就是无需遍历的版本标记。
        if (!configChanged && current != null && current.sourceColumns() == columns && current.displayMode() == displayMode) {
            return;
        }
        renderData = buildRenderData(config, columns, displayMode);
        drownedRenderData = buildDrownedRenderData(config, columns.stream()
                .map(column -> new LightOverlayState.MarkerColumn(column.key(), column.minY(), column.markers().stream()
                        .filter(marker -> marker.riskType() == LightOverlayState.RiskType.DROWNED).toList()))
                .filter(column -> !column.markers().isEmpty()).toList(), displayMode);
    }

    public static void submit(Vec3 camera, PoseStack poseStack, SubmitNodeCollector collector) {
        ClientConfigSnapshot config = ClientConfig.snapshot();
        submitSlimeChunkBoundaries(config, camera, poseStack, collector);
        RenderData data = renderData;
        if (data == null) {
            return;
        }
        Direction numberDirection = config.lightOverlayNumberRotation
                ? Direction.fromYRot(Minecraft.getInstance().gameRenderer.getMainCamera().yRot())
                : Direction.NORTH;
        if (data.displayMode() != LightOverlayState.DisplayMode.CROSSES) {
            // 方框数字样式：数字平面置于方框内部，方框单独使用线段渲染以保持清晰边界。
            Identifier numberTexture = data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS
                    ? MEDIUM_NUMBER_TEXTURE : NUMBER_TEXTURE;
            RenderType numberRenderType = config.lightOverlayRenderThrough
                    ? RenderTypes.textSeeThrough(numberTexture) : RenderTypes.text(numberTexture);
            renderGeometry(camera, poseStack,
                    (stack, geometry) -> collector.submitCustomGeometry(stack, numberRenderType, geometry::render),
                    (pose, buffer) -> submitNumbers(pose, buffer, data, camera, numberDirection));
            if (data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                RenderType lineRenderType = config.lightOverlayRenderThrough
                        ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent();
                renderGeometry(camera, poseStack,
                        (stack, geometry) -> collector.submitCustomGeometry(stack, lineRenderType, geometry::render),
                        (pose, buffer) -> submitLines(config, pose, buffer, data, camera));
            }
        } else {
            RenderType lineRenderType = config.lightOverlayRenderThrough
                    ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent();
            renderGeometry(camera, poseStack,
                    (stack, geometry) -> collector.submitCustomGeometry(stack, lineRenderType, geometry::render),
                    (pose, buffer) -> submitLines(config, pose, buffer, data, camera));
        }
    }

    public static void render(Vec3 camera, PoseStack poseStack, MultiBufferSource.BufferSource buffers) {
        ClientConfigSnapshot config = ClientConfig.snapshot();
        // Forge 26.1.2 走 MultiBufferSource 通道，边框必须在这里绘制，不能只画在 submit 通道。
        renderSlimeChunkBoundaries(config, camera, poseStack, buffers);
        RenderData data = renderData;
        if (data == null) {
            return;
        }
        Direction numberDirection = config.lightOverlayNumberRotation
                ? Direction.fromYRot(Minecraft.getInstance().gameRenderer.getMainCamera().yRot())
                : Direction.NORTH;
        if (data.displayMode() != LightOverlayState.DisplayMode.CROSSES) {
            Identifier numberTexture = data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS
                    ? MEDIUM_NUMBER_TEXTURE : NUMBER_TEXTURE;
            RenderType numberRenderType = config.lightOverlayRenderThrough
                    ? RenderTypes.textSeeThrough(numberTexture) : RenderTypes.text(numberTexture);
            renderGeometry(camera, poseStack,
                    (stack, geometry) -> geometry.render(
                            stack.last(), buffers.getBuffer(numberRenderType)),
                    (pose, buffer) -> submitNumbers(pose, buffer, data, camera, numberDirection));
            if (data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                RenderType lineRenderType = config.lightOverlayRenderThrough
                        ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent();
                renderGeometry(camera, poseStack,
                        (stack, geometry) -> geometry.render(
                                stack.last(), buffers.getBuffer(lineRenderType)),
                        (pose, buffer) -> submitLines(config, pose, buffer, data, camera));
            }
        } else {
            RenderType lineRenderType = config.lightOverlayRenderThrough
                    ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent();
            renderGeometry(camera, poseStack,
                    (stack, geometry) -> geometry.render(
                            stack.last(), buffers.getBuffer(lineRenderType)),
                    (pose, buffer) -> submitLines(config, pose, buffer, data, camera));
        }
        if (!config.lightOverlayRenderThrough) {
            RenderData drowned = visibleDrownedData(config, camera, data.displayMode());
            if (drowned != null && drowned.renderableCount() > 0) {
                RenderType type = data.displayMode() == LightOverlayState.DisplayMode.CROSSES
                        ? SEE_THROUGH_LINES : RenderTypes.textSeeThrough(
                                data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS
                                        ? MEDIUM_NUMBER_TEXTURE : NUMBER_TEXTURE);
                renderGeometry(drowned, camera, poseStack,
                        (stack, geometry) -> geometry.render(stack.last(), buffers.getBuffer(type)),
                        (pose, buffer) -> {
                            if (data.displayMode() == LightOverlayState.DisplayMode.CROSSES) {
                                submitLines(config, pose, buffer, drowned, camera);
                            } else {
                                submitNumbers(pose, buffer, drowned, camera, numberDirection);
                            }
                        });
                if (data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                    renderGeometry(drowned, camera, poseStack,
                            (stack, geometry) -> geometry.render(stack.last(), buffers.getBuffer(SEE_THROUGH_LINES)),
                            (pose, buffer) -> submitLines(config, pose, buffer, drowned, camera));
                }
            }
        }
    }

    /**
     * 在当前世界渲染通道结束前提交覆盖层使用的批次。
     * Forge 26.1.2 的帧通道不会自动提交自定义的透视渲染类型；若延后到原版阶段提交，
     * 其时的视图矩阵已切换，标记会随相机移动。
     */
    public static void endBatches(MultiBufferSource.BufferSource buffers) {
        // 边框独立于风险标记：即使没有标记数据，也要提交边框使用的线批次。
        buffers.endBatch(ClientConfig.isLightOverlayRenderThrough()
                ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent());
        RenderData data = renderData;
        if (data == null) {
            return;
        }
        if (data.displayMode() != LightOverlayState.DisplayMode.CROSSES) {
            Identifier numberTexture = data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS
                    ? MEDIUM_NUMBER_TEXTURE : NUMBER_TEXTURE;
            buffers.endBatch(ClientConfig.isLightOverlayRenderThrough()
                    ? RenderTypes.textSeeThrough(numberTexture) : RenderTypes.text(numberTexture));
        }
        if (data.displayMode() == LightOverlayState.DisplayMode.CROSSES
                || data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
            buffers.endBatch(ClientConfig.isLightOverlayRenderThrough()
                    ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent());
        }
        if (!ClientConfig.isLightOverlayRenderThrough()) {
            buffers.endBatch(SEE_THROUGH_LINES);
            buffers.endBatch(RenderTypes.textSeeThrough(NUMBER_TEXTURE));
            buffers.endBatch(RenderTypes.textSeeThrough(MEDIUM_NUMBER_TEXTURE));
        }
    }

    private static void submitSlimeChunkBoundaries(ClientConfigSnapshot config, Vec3 camera,
            PoseStack poseStack, SubmitNodeCollector collector) {
        List<SlimeChunkOverlay.Boundary> boundaries = slimeChunkBoundaries;
        if (!shouldRenderSlimeChunkBoundaries(config, boundaries)) return;
        int color = boundaryColor(config);
        float width = boundaryWidth(config);
        poseStack.pushPose();
        collector.submitCustomGeometry(poseStack, boundaryRenderType(config),
                (pose, buffer) -> submitSlimeChunkBoundaryLines(pose, buffer, boundaries, camera, color, width));
        poseStack.popPose();
    }

    /** Forge 26.1.2 的覆盖层走 MultiBufferSource 通道，边框需要在这里单独提交。 */
    private static void renderSlimeChunkBoundaries(ClientConfigSnapshot config, Vec3 camera,
            PoseStack poseStack, MultiBufferSource.BufferSource buffers) {
        List<SlimeChunkOverlay.Boundary> boundaries = slimeChunkBoundaries;
        if (!shouldRenderSlimeChunkBoundaries(config, boundaries)) return;
        poseStack.pushPose();
        submitSlimeChunkBoundaryLines(poseStack.last(), buffers.getBuffer(boundaryRenderType(config)),
                boundaries, camera, boundaryColor(config), boundaryWidth(config));
        poseStack.popPose();
    }

    private static boolean shouldRenderSlimeChunkBoundaries(ClientConfigSnapshot config,
            List<SlimeChunkOverlay.Boundary> boundaries) {
        return LightOverlayState.isEnabled() && config.lightOverlaySlimeChunkBoundaries
                && !boundaries.isEmpty() && Minecraft.getInstance().level != null;
    }

    private static int boundaryColor(ClientConfigSnapshot config) {
        return (Math.min(160, config.lightOverlayMarkerAlpha) << 24) | config.lightOverlaySlimeColorRgb;
    }

    private static float boundaryWidth(ClientConfigSnapshot config) {
        return Math.min(1.5F, (float) config.lightOverlayNearLineWidth);
    }

    private static RenderType boundaryRenderType(ClientConfigSnapshot config) {
        return config.lightOverlayRenderThrough ? SEE_THROUGH_LINES : RenderTypes.linesTranslucent();
    }

    /** 每个区块 4 条水平闭合环与 4 条竖直棱，供 submit 与 MultiBufferSource 两条通道共用。 */
    private static void submitSlimeChunkBoundaryLines(PoseStack.Pose pose, VertexConsumer buffer,
            List<SlimeChunkOverlay.Boundary> boundaries, Vec3 camera, int color, float width) {
        for (SlimeChunkOverlay.Boundary boundary : boundaries) {
            double x0 = boundary.chunkX() * 16.0 - camera.x();
            double x1 = x0 + 16;
            double z0 = boundary.chunkZ() * 16.0 - camera.z();
            double z1 = z0 + 16;
            double y0 = boundary.minY() - camera.y();
            double y1 = boundary.maxY() - camera.y();
            for (int worldY : boundary.horizontalLineYs()) {
                double y = worldY - camera.y();
                line(pose, buffer, x0, y, z0, x1, y, z0, color, width);
                line(pose, buffer, x1, y, z0, x1, y, z1, color, width);
                line(pose, buffer, x1, y, z1, x0, y, z1, color, width);
                line(pose, buffer, x0, y, z1, x0, y, z0, color, width);
            }
            line(pose, buffer, x0, y0, z0, x0, y1, z0, color, width);
            line(pose, buffer, x1, y0, z0, x1, y1, z0, color, width);
            line(pose, buffer, x1, y0, z1, x1, y1, z1, color, width);
            line(pose, buffer, x0, y0, z1, x0, y1, z1, color, width);
        }
    }

    private static RenderData visibleDrownedData(
            ClientConfigSnapshot config, Vec3 camera, LightOverlayState.DisplayMode mode
    ) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderData source = drownedRenderData;
        if (source == null || minecraft.level == null || minecraft.player == null) return null;
        List<LightOverlayState.MarkerColumn> columns = source.sourceColumns().stream()
                .map(column -> new LightOverlayState.MarkerColumn(column.key(), column.minY(), column.markers().stream()
                        .filter(marker -> minecraft.level.clip(new ClipContext(camera, Vec3.atCenterOf(marker.pos()),
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, minecraft.player)).getType() == HitResult.Type.MISS).toList()))
                .filter(column -> !column.markers().isEmpty()).toList();
        // 溺尸几何使用独立缓存，避免把仅含溺尸的列写进主覆盖层缓存，导致下次刷新全量重建。
        return buildDrownedRenderData(config, columns, mode);
    }

    private static void renderGeometry(
            Vec3 camera, PoseStack poseStack, GeometrySink sink, GeometryRenderer renderer
    ) {
        renderGeometry(renderData, camera, poseStack, sink, renderer);
    }

    private static void renderGeometry(
            RenderData data, Vec3 camera, PoseStack poseStack, GeometrySink sink, GeometryRenderer renderer
    ) {
        if (data == null || data.renderableCount() == 0 || Minecraft.getInstance().level == null) {
            return;
        }

        poseStack.pushPose();
        // 顶点在提交时先转换为相机相对坐标，避免大世界坐标分别转 float 后再相减造成精度损失。
        sink.submit(poseStack, renderer);
        poseStack.popPose();
    }

    private static RenderData buildRenderData(
            ClientConfigSnapshot config,
            List<LightOverlayState.MarkerColumn> columns, LightOverlayState.DisplayMode displayMode
    ) {
        RenderDataBuild build = buildRenderData(config, columns, displayMode, columnGeometry);
        columnGeometry = build.geometry();
        return build.data();
    }

    private static RenderData buildDrownedRenderData(
            ClientConfigSnapshot config,
            List<LightOverlayState.MarkerColumn> columns, LightOverlayState.DisplayMode displayMode
    ) {
        RenderDataBuild build = buildRenderData(config, columns, displayMode, drownedGeometry);
        drownedGeometry = build.geometry();
        return build.data();
    }

    private static RenderDataBuild buildRenderData(
            ClientConfigSnapshot config,
            List<LightOverlayState.MarkerColumn> columns, LightOverlayState.DisplayMode displayMode,
            Map<Long, ColumnRenderData> previousGeometry
    ) {
        Map<Long, ColumnRenderData> nextGeometry = new HashMap<>(columns.size());
        List<ColumnRenderData> visibleGeometry = new ArrayList<>(columns.size());
        int totalLines = 0;
        int totalQuads = 0;
        for (LightOverlayState.MarkerColumn column : columns) {
            ColumnRenderData geometry = previousGeometry.get(column.key());
            // 列内容是不可变列表，按值比较即可复用几何；引用比较会因溺尸列每帧重建而永远失配。
            if (geometry == null || !geometry.sourceMarkers().equals(column.markers())
                    || geometry.displayMode() != displayMode) {
                geometry = buildColumnRenderData(config, column.markers(), displayMode);
            }
            nextGeometry.put(column.key(), geometry);
            visibleGeometry.add(geometry);
            totalLines += geometry.lineCount();
            totalQuads += geometry.numberQuads().size();
        }
        return new RenderDataBuild(
                new RenderData(columns, displayMode, List.copyOf(visibleGeometry), totalLines, totalQuads),
                nextGeometry);
    }

    private static ColumnRenderData buildColumnRenderData(
            ClientConfigSnapshot config,
            List<LightOverlayState.Marker> markers, LightOverlayState.DisplayMode displayMode
    ) {
        GeometryBuilder geometry = new GeometryBuilder(markers.size());
        for (LightOverlayState.Marker marker : markers) {
            if (displayMode == LightOverlayState.DisplayMode.NUMBERS) {
                addNumber(config, geometry, marker, false);
                continue;
            }
            if (displayMode == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                addNumber(config, geometry, marker, true);
                // 绿色标记表示光照已高于刷怪阈值，只显示数字，不再绘制外围边框。
                if (marker.isRisk()) {
                    addNumberBox(config, geometry, marker);
                }
                continue;
            }
            if (!marker.isRisk()) {
                continue;
            }
            double x0 = marker.pos().getX() + CROSS_MARGIN;
            double x1 = marker.pos().getX() + 1.0D - CROSS_MARGIN;
            double y = marker.pos().getY() + SURFACE_OFFSET;
            double z0 = marker.pos().getZ() + CROSS_MARGIN;
            double z1 = marker.pos().getZ() + 1.0D - CROSS_MARGIN;
            int color = markerColor(config, marker);
            geometry.add(x0, y, z0, x1, y, z1, color);
            geometry.add(x1, y, z0, x0, y, z1, color);
        }
        return geometry.build(markers, displayMode);
    }

    private static void addNumber(
            ClientConfigSnapshot config, GeometryBuilder geometry, LightOverlayState.Marker marker, boolean boxed
    ) {
        geometry.addNumber(marker.pos().getX() + NUMBER_OFFSET_X,
                marker.pos().getY() + SURFACE_OFFSET,
                marker.pos().getZ() + BOXED_NUMBER_OFFSET_Z,
                marker.blockLight(), markerColor(config, marker), boxed ? (float) NUMBER_SIZE : 1.0F,
                boxed ? 0.0F : (float) NUMBER_OFFSET_Z);
    }

    private static void addNumberBox(
            ClientConfigSnapshot config, GeometryBuilder geometry, LightOverlayState.Marker marker
    ) {
        double x0 = marker.pos().getX() + NUMBER_MARGIN;
        double x1 = marker.pos().getX() + 1.0D - NUMBER_MARGIN;
        double y = marker.pos().getY() + SURFACE_OFFSET;
        double z0 = marker.pos().getZ() + NUMBER_MARGIN;
        double z1 = marker.pos().getZ() + 1.0D - NUMBER_MARGIN;
        int color = markerColor(config, marker);
        geometry.add(x0, y, z0, x0, y, z1, color);
        geometry.add(x0, y, z1, x1, y, z1, color);
        geometry.add(x1, y, z1, x1, y, z0, color);
        geometry.add(x1, y, z0, x0, y, z0, color);
    }

    private static int markerColor(ClientConfigSnapshot config, LightOverlayState.Marker marker) {
        return switch (marker.riskType()) {
            case SLIME -> ((config.lightOverlayMarkerAlpha << 24) | config.lightOverlaySlimeColorRgb);
            case DROWNED -> ((config.lightOverlayMarkerAlpha << 24) | config.lightOverlayDrownedColorRgb);
            case NORMAL -> marker.blockLight() > 0
                    ? ((config.lightOverlayMarkerAlpha << 24) | config.lightOverlaySafeColorRgb)
                    : marker.nightOnly()
                            ? ((config.lightOverlayMarkerAlpha << 24) | config.lightOverlayNightRiskColorRgb)
                            : ((config.lightOverlayMarkerAlpha << 24) | config.lightOverlayAlwaysRiskColorRgb);
        };
    }

    private static void submitLines(
            ClientConfigSnapshot config, PoseStack.Pose pose, VertexConsumer buffer, RenderData data, Vec3 camera
    ) {
        for (ColumnRenderData column : data.columns()) {
            double[] coordinates = column.coordinates();
            int[] colors = column.colors();
            for (int line = 0, offset = 0; line < column.lineCount(); line++, offset += 6) {
                double x1 = coordinates[offset] - camera.x();
                double y1 = coordinates[offset + 1] - camera.y();
                double z1 = coordinates[offset + 2] - camera.z();
                double x2 = coordinates[offset + 3] - camera.x();
                double y2 = coordinates[offset + 4] - camera.y();
                double z2 = coordinates[offset + 5] - camera.z();
                line(pose, buffer,
                        x1, y1, z1, x2, y2, z2,
                        colors[line], scaledLineWidth(config, (float) config.lightOverlayNearLineWidth,
                                x1, y1, z1, x2, y2, z2));
            }
        }
    }

    private static float scaledLineWidth(ClientConfigSnapshot config, float baseWidth,
                                         double x1, double y1, double z1,
                                         double x2, double y2, double z2) {
        double x = (x1 + x2) * 0.5D;
        double y = (y1 + y2) * 0.5D;
        double z = (z1 + z2) * 0.5D;
        double distanceSquared = x * x + y * y + z * z;
        if (distanceSquared <= LINE_WIDTH_REFERENCE_DISTANCE_SQUARED) {
            return baseWidth;
        }
        double distance = Math.sqrt(distanceSquared);
        return Math.max((float) config.lightOverlayFarLineWidth,
                (float) (baseWidth * LINE_WIDTH_REFERENCE_DISTANCE / distance));
    }

    private static void submitNumbers(
            PoseStack.Pose pose, VertexConsumer buffer, RenderData data, Vec3 camera, Direction direction
    ) {
        for (ColumnRenderData column : data.columns()) {
            for (NumberQuad quad : column.numberQuads()) {
                float x = (float) (quad.x() - camera.x());
                float y = (float) (quad.y() - camera.y());
                float z = (float) (quad.z() - camera.z());
                float offset = quad.directionOffset();
                switch (direction) {
                    case SOUTH -> z -= offset;
                    case EAST -> x -= offset;
                    case WEST -> x += offset;
                    default -> z += offset;
                }
                float size = quad.size();
                float u = (quad.value() & 3) * NUMBER_TEXTURE_CELL_SIZE;
                float v = (quad.value() >> 2) * NUMBER_TEXTURE_CELL_SIZE;
                switch (direction) {
                    case SOUTH -> submitNumberQuad(pose, buffer, quad.color(), x + size, y, z + size,
                            x + size, z, x, z, x, z + size, u, v);
                    case EAST -> submitNumberQuad(pose, buffer, quad.color(), x + size, y, z,
                            x, z, x, z + size, x + size, z + size, u, v);
                    case WEST -> submitNumberQuad(pose, buffer, quad.color(), x, y, z + size,
                            x + size, z + size, x + size, z, x, z, u, v);
                    default -> submitNumberQuad(pose, buffer, quad.color(), x, y, z,
                            x, z + size, x + size, z + size, x + size, z, u, v);
                }
            }
        }
    }

    /** 按左上、左下、右下、右上的顺序提交数字四边形。 */
    private static void submitNumberQuad(
            PoseStack.Pose pose, VertexConsumer buffer, int color,
            float topLeftX, float y, float topLeftZ,
            float bottomLeftX, float bottomLeftZ,
            float bottomRightX, float bottomRightZ,
            float topRightX, float topRightZ,
            float u, float v
    ) {
        buffer.addVertex(pose, topLeftX, y, topLeftZ)
                .setUv(u, v).setUv2(FULL_BRIGHT_LIGHT, FULL_BRIGHT_LIGHT).setColor(color);
        buffer.addVertex(pose, bottomLeftX, y, bottomLeftZ)
                .setUv(u, v + NUMBER_TEXTURE_CELL_SIZE)
                .setUv2(FULL_BRIGHT_LIGHT, FULL_BRIGHT_LIGHT).setColor(color);
        buffer.addVertex(pose, bottomRightX, y, bottomRightZ)
                .setUv(u + NUMBER_TEXTURE_CELL_SIZE, v + NUMBER_TEXTURE_CELL_SIZE)
                .setUv2(FULL_BRIGHT_LIGHT, FULL_BRIGHT_LIGHT).setColor(color);
        buffer.addVertex(pose, topRightX, y, topRightZ)
                .setUv(u + NUMBER_TEXTURE_CELL_SIZE, v)
                .setUv2(FULL_BRIGHT_LIGHT, FULL_BRIGHT_LIGHT).setColor(color);
    }

    private static void line(
            PoseStack.Pose pose, VertexConsumer buffer,
            double x1, double y1, double z1, double x2, double y2, double z2,
            int color, float lineWidth
    ) {
        float nx = (float) (x2 - x1);
        float ny = (float) (y2 - y1);
        float nz = (float) (z2 - z1);
        buffer.addVertex(pose, (float) x1, (float) y1, (float) z1)
                .setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(lineWidth);
        buffer.addVertex(pose, (float) x2, (float) y2, (float) z2)
                .setColor(color).setNormal(pose, nx, ny, nz).setLineWidth(lineWidth);
    }

    private record RenderData(
            List<LightOverlayState.MarkerColumn> sourceColumns, LightOverlayState.DisplayMode displayMode,
            List<ColumnRenderData> columns, int lineCount, int quadCount
    ) {
        private int renderableCount() {
            return lineCount + quadCount;
        }
    }

    private record RenderDataBuild(RenderData data, Map<Long, ColumnRenderData> geometry) {
    }

    private record ColumnRenderData(
            List<LightOverlayState.Marker> sourceMarkers, LightOverlayState.DisplayMode displayMode,
            double[] coordinates, int[] colors, int lineCount, List<NumberQuad> numberQuads
    ) {
    }

    private record NumberQuad(
            double x, double y, double z, int value, int color, float size, float directionOffset
    ) {
    }

    private static final class GeometryBuilder {
        private double[] coordinates;
        private int[] colors;
        private int lineCount;
        private final List<NumberQuad> numberQuads = new ArrayList<>();

        private GeometryBuilder(int markerCount) {
            int initialLines = Math.max(16, markerCount * 2);
            coordinates = new double[initialLines * 6];
            colors = new int[initialLines];
        }

        private void add(double x1, double y1, double z1, double x2, double y2, double z2, int color) {
            ensureCapacity(lineCount + 1);
            int offset = lineCount * 6;
            coordinates[offset] = x1;
            coordinates[offset + 1] = y1;
            coordinates[offset + 2] = z1;
            coordinates[offset + 3] = x2;
            coordinates[offset + 4] = y2;
            coordinates[offset + 5] = z2;
            colors[lineCount] = color;
            lineCount++;
        }

        private void addNumber(
                double x, double y, double z, int value, int color, float size, float directionOffset
        ) {
            numberQuads.add(new NumberQuad(x, y, z, value, color, size, directionOffset));
        }

        private void ensureCapacity(int requiredLines) {
            if (requiredLines <= colors.length) {
                return;
            }
            int newLength = Math.max(requiredLines, colors.length * 2);
            coordinates = Arrays.copyOf(coordinates, newLength * 6);
            colors = Arrays.copyOf(colors, newLength);
        }

        private ColumnRenderData build(
                List<LightOverlayState.Marker> markers, LightOverlayState.DisplayMode displayMode
        ) {
            return new ColumnRenderData(
                    markers,
                    displayMode,
                    Arrays.copyOf(coordinates, lineCount * 6),
                    Arrays.copyOf(colors, lineCount),
                    lineCount,
                    List.copyOf(numberQuads)
            );
        }
    }

    @FunctionalInterface
    private interface GeometrySink {
        void submit(PoseStack poseStack, GeometryRenderer renderer);
    }

    @FunctionalInterface
    private interface GeometryRenderer {
        void render(PoseStack.Pose pose, VertexConsumer buffer);
    }
}
