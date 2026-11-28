package com.sakurakugu.autotorch.client;

import net.minecraft.client.renderer.Tessellator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/** 在可生成怪物的地面上，将缓存的光照等级绘制为交叉、纹理数字或方框数字。 */
public final class LightOverlayRenderer {
    private static final ResourceLocation NUMBER_TEXTURE =
            new ResourceLocation("autotorch", "textures/misc/light_level_numbers_large.png");
    private static final ResourceLocation MEDIUM_NUMBER_TEXTURE =
            new ResourceLocation("autotorch", "textures/misc/light_level_numbers_medium.png");
    private static final int FULL_BRIGHT_LIGHT = 0xF0;
    private static final double SURFACE_OFFSET = 0.0125D;
    private static final double CROSS_MARGIN = 0.14D;
    // 图集中的字形已在 64x64 单元格内居中。
    private static final double NUMBER_OFFSET_X = 0.0D;
    private static final double NUMBER_OFFSET_Z = 0.25D;
    private static final double BOXED_NUMBER_OFFSET_Z = 0.0D;
    private static final double NUMBER_MARGIN = 0.1D;
    private static final double NUMBER_SIZE = 1.0D;
    private static final float NUMBER_TEXTURE_CELL_SIZE = 0.25F;
    private static final List<LightOverlayState.Marker> NO_MARKERS = Collections.emptyList();
    private static final List<SlimeChunkOverlay.Boundary> NO_BOUNDARIES = Collections.emptyList();
    private static volatile RenderData renderData;
    private static volatile List<SlimeChunkOverlay.Boundary> slimeChunkBoundaries = NO_BOUNDARIES;
    private static ClientConfigSnapshot renderedConfig;

    private LightOverlayRenderer() {
    }

    public static void extract() {
        // 边框独立于风险标记，空地面或铺设完成后也需要发布。
        slimeChunkBoundaries = LightOverlayState.isEnabled()
                ? LightOverlayState.slimeChunkBoundaries() : NO_BOUNDARIES;
        List<LightOverlayState.Marker> markers = LightOverlayState.isEnabled()
                ? LightOverlayState.markers() : NO_MARKERS;
        LightOverlayState.DisplayMode displayMode = LightOverlayState.displayMode();
        RenderData current = renderData;
        // 扫描完成时状态会发布新的不可变列表，因此列表身份就是无需遍历的版本标记。
        if (renderedConfig == ClientConfig.snapshot() && current != null && current.sourceMarkers() == markers && current.displayMode() == displayMode) {
            return;
        }
        renderedConfig = ClientConfig.snapshot();
        renderData = buildRenderData(markers, displayMode);
    }

    public static void render(Vec3 camera) {
        renderSlimeChunkBoundaries(camera);
        renderData(camera, renderData, false);
    }

    /** 固定管线绘制史莱姆区块边界：每块 4 条水平闭合环与 4 条竖直棱。 */
    private static void renderSlimeChunkBoundaries(Vec3 camera) {
        List<SlimeChunkOverlay.Boundary> boundaries = slimeChunkBoundaries;
        ClientConfigSnapshot config = ClientConfig.snapshot();
        if (!LightOverlayState.isEnabled() || !config.lightOverlaySlimeChunkBoundaries
                || boundaries.isEmpty() || Minecraft.getMinecraft().theWorld == null) {
            return;
        }
        int color = (Math.min(160, config.lightOverlayMarkerAlpha) << 24) | config.lightOverlaySlimeColorRgb;
        float width = Math.min(1.5F, (float) config.lightOverlayNearLineWidth);
        setupLineRenderState();
        GlStateManager.lineWidth(width);
        GL11.glColor4ub((byte) ((color >> 16) & 0xFF), (byte) ((color >> 8) & 0xFF),
                (byte) (color & 0xFF), (byte) ((color >>> 24) & 0xFF));
        GL11.glBegin(GL11.GL_LINES);
        try {
            for (SlimeChunkOverlay.Boundary boundary : boundaries) {
                double x0 = boundary.chunkX() * 16.0D - camera.xCoord;
                double x1 = x0 + 16.0D;
                double z0 = boundary.chunkZ() * 16.0D - camera.zCoord;
                double z1 = z0 + 16.0D;
                double y0 = boundary.minY() - camera.yCoord;
                double y1 = boundary.maxY() - camera.yCoord;
                for (Integer worldY : boundary.horizontalLineYs()) {
                    double y = worldY - camera.yCoord;
                    boundaryLine(x0, y, z0, x1, y, z0);
                    boundaryLine(x1, y, z0, x1, y, z1);
                    boundaryLine(x1, y, z1, x0, y, z1);
                    boundaryLine(x0, y, z1, x0, y, z0);
                }
                boundaryLine(x0, y0, z0, x0, y1, z0);
                boundaryLine(x1, y0, z0, x1, y1, z0);
                boundaryLine(x1, y0, z1, x1, y1, z1);
                boundaryLine(x0, y0, z1, x0, y1, z1);
            }
        } finally {
            GL11.glEnd();
            clearLineRenderState();
        }
    }

    private static void boundaryLine(double x1, double y1, double z1, double x2, double y2, double z2) {
        GL11.glVertex3d(x1, y1, z1);
        GL11.glVertex3d(x2, y2, z2);
    }

    private static void renderFiltered(
            Vec3 camera,
            Predicate<LightOverlayState.Marker> filter
    ) {
        RenderData current = renderData;
        if (current == null) return;
        RenderData filtered = buildRenderData(
                current.sourceMarkers(), current.displayMode(), filter, 8);
        renderData(camera, filtered, true);
    }

    public static void renderWaterVisible(
            Vec3 camera, Predicate<Vec3> isVisibleTarget
    ) {
        renderFiltered(camera,
                marker -> marker.riskType() == LightOverlayState.RiskType.DROWNED
                        && isVisibleTarget.test(markerTarget(marker)));
    }

    private static Vec3 markerTarget(LightOverlayState.Marker marker) {
        return Vec3.createVectorHelper(
                marker.pos().getX() + 0.5D,
                marker.pos().getY() + SURFACE_OFFSET,
                marker.pos().getZ() + 0.5D
        );
    }

    private static void setupWaterVisibleRenderState() {
        // 世界渲染回调会继承当前状态，纯色线条需要显式关闭纹理。
        GlStateManager.disableTexture();
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
        );
        GlStateManager.disableDepthTest();
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();

        GlStateManager.pushMatrix();
        GlStateManager.scalef(0.99975586F, 0.99975586F, 0.99975586F);
        GlStateManager.lineWidth(Math.max(
                ((float) ClientConfig.snapshot().lightOverlayNearLineWidth),
                (float) Minecraft.getMinecraft().displayWidth / 1920.0F
                        * ((float) ClientConfig.snapshot().lightOverlayNearLineWidth)
        ));
    }

    private static void clearWaterVisibleRenderState() {
        GlStateManager.lineWidth(1.0F);
        GlStateManager.popMatrix();

        GlStateManager.enableCull();
        GlStateManager.depthMask(true);
        GlStateManager.enableDepthTest();
        GlStateManager.disableBlend();
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        GlStateManager.enableTexture();
    }

    private static void renderData(Vec3 camera, RenderData data, boolean waterVisible) {
        if (data == null || Minecraft.getMinecraft().theWorld == null) {
            return;
        }
        if (data.displayMode() != LightOverlayState.DisplayMode.CROSSES) {
            renderNumbers(camera, data, waterVisible);
            if (data.displayMode() == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                renderLines(camera, data, waterVisible);
            }
        } else {
            renderLines(camera, data, waterVisible);
        }
    }

    private static void renderLines(Vec3 camera, RenderData data, boolean waterVisible) {
        if (data.lineCount() == 0) {
            return;
        }
        if (waterVisible) {
            setupWaterVisibleRenderState();
        } else {
            setupLineRenderState();
        }
        // 旧版固定管线的线宽是 draw call 状态，逐段提交才能让远近线段使用不同宽度。
        submitLines(Pose.INSTANCE, null, data, camera);
        if (waterVisible) {
            clearWaterVisibleRenderState();
        } else {
            clearLineRenderState();
        }
    }

    private static void renderNumbers(Vec3 camera, RenderData data, boolean waterVisible) {
        if (data.numberQuads().isEmpty()) {
            return;
        }
        setupNumberRenderState(waterVisible, data.displayMode());
        Tessellator tesselator = Tessellator.instance;
        tesselator.startDrawingQuads();
        // 顶点在提交时转换为相机相对坐标，避免大世界坐标分别转 float 后再相减造成精度损失。
        submitNumbers(Pose.INSTANCE, new VertexConsumer(tesselator), data, camera);
        tesselator.draw();
        clearNumberRenderState(waterVisible);
    }

    private static void setupLineRenderState() {
        GlStateManager.disableTexture();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        if (ClientConfig.isLightOverlayRenderThrough()) {
            GlStateManager.disableDepthTest();
        } else {
            GlStateManager.enableDepthTest();
        }
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.lineWidth(((float) ClientConfig.snapshot().lightOverlayNearLineWidth));
    }

    private static void clearLineRenderState() {
        GlStateManager.lineWidth(1.0F);
        GlStateManager.enableCull();
        GlStateManager.depthMask(true);
        GlStateManager.disableBlend();
        GlStateManager.enableTexture();
        GlStateManager.enableDepthTest();
    }

    private static void setupNumberRenderState(boolean waterVisible, LightOverlayState.DisplayMode displayMode) {
        GlStateManager.enableTexture();
        GlStateManager.enableBlend();
        GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        if (waterVisible || ClientConfig.isLightOverlayRenderThrough()) {
            GlStateManager.disableDepthTest();
        } else {
            GlStateManager.enableDepthTest();
        }
        GlStateManager.depthMask(false);
        GlStateManager.disableCull();
        GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        Minecraft.getMinecraft().getTextureManager().bindTexture(
                displayMode == LightOverlayState.DisplayMode.BOXED_NUMBERS
                        ? MEDIUM_NUMBER_TEXTURE : NUMBER_TEXTURE);
    }

    private static void clearNumberRenderState(boolean waterVisible) {
        GlStateManager.enableCull();
        GlStateManager.depthMask(true);
        GlStateManager.enableDepthTest();
        GlStateManager.disableBlend();
        GlStateManager.enableTexture();
    }

    private static RenderData buildRenderData(
            List<LightOverlayState.Marker> markers, LightOverlayState.DisplayMode displayMode
    ) {
        return buildRenderData(markers, displayMode, marker -> true, markers.size());
    }

    private static RenderData buildRenderData(
            List<LightOverlayState.Marker> markers, LightOverlayState.DisplayMode displayMode,
            Predicate<LightOverlayState.Marker> filter, int expectedMarkerCount
    ) {
        GeometryBuilder geometry = new GeometryBuilder(expectedMarkerCount);
        for (LightOverlayState.Marker marker : markers) {
            if (!filter.test(marker)) {
                continue;
            }
            if (displayMode == LightOverlayState.DisplayMode.NUMBERS) {
                addNumber(geometry, marker, false);
                continue;
            }
            if (displayMode == LightOverlayState.DisplayMode.BOXED_NUMBERS) {
                addNumber(geometry, marker, true);
                if (marker.isRisk()) {
                    addBox(geometry, marker, markerColor(marker));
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
            int color = markerColor(marker);
            geometry.add(x0, y, z0, x1, y, z1, color);
            geometry.add(x1, y, z0, x0, y, z1, color);
        }
        return geometry.build(markers, displayMode);
    }

    private static void addNumber(
            GeometryBuilder geometry, LightOverlayState.Marker marker, boolean boxed
    ) {
        geometry.addNumber(marker.pos().getX() + NUMBER_OFFSET_X,
                marker.pos().getY() + SURFACE_OFFSET,
                marker.pos().getZ() + BOXED_NUMBER_OFFSET_Z,
                marker.blockLight(), markerColor(marker), (float) NUMBER_SIZE,
                boxed ? 0.0F : (float) NUMBER_OFFSET_Z);
    }

    private static void addBox(GeometryBuilder geometry, LightOverlayState.Marker marker, int color) {
        double x0 = marker.pos().getX() + NUMBER_MARGIN;
        double x1 = marker.pos().getX() + 1.0D - NUMBER_MARGIN;
        double z0 = marker.pos().getZ() + NUMBER_MARGIN;
        double z1 = marker.pos().getZ() + 1.0D - NUMBER_MARGIN;
        double y = marker.pos().getY() + SURFACE_OFFSET;
        geometry.add(x0, y, z0, x1, y, z0, color);
        geometry.add(x1, y, z0, x1, y, z1, color);
        geometry.add(x1, y, z1, x0, y, z1, color);
        geometry.add(x0, y, z1, x0, y, z0, color);
    }

    private static int markerColor(LightOverlayState.Marker marker) {
        if (marker.riskType() == LightOverlayState.RiskType.SLIME) {
            return (ClientConfig.snapshot().lightOverlayMarkerAlpha << 24 | ClientConfig.snapshot().lightOverlaySlimeColorRgb);
        }
        if (marker.riskType() == LightOverlayState.RiskType.DROWNED) {
            return (ClientConfig.snapshot().lightOverlayMarkerAlpha << 24 | ClientConfig.snapshot().lightOverlayDrownedColorRgb);
        }
        return marker.blockLight() > 0 ? (ClientConfig.snapshot().lightOverlayMarkerAlpha << 24 | ClientConfig.snapshot().lightOverlaySafeColorRgb)
                : marker.nightOnly() ? (ClientConfig.snapshot().lightOverlayMarkerAlpha << 24 | ClientConfig.snapshot().lightOverlayNightRiskColorRgb) : (ClientConfig.snapshot().lightOverlayMarkerAlpha << 24 | ClientConfig.snapshot().lightOverlayAlwaysRiskColorRgb);
    }

    private static void submitLines(Pose pose, VertexConsumer buffer, RenderData data, Vec3 camera) {
        double[] coordinates = data.coordinates();
        int[] colors = data.colors();
        for (int line = 0, offset = 0; line < data.lineCount(); line++, offset += 6) {
            line(pose, buffer,
                    coordinates[offset], coordinates[offset + 1], coordinates[offset + 2],
                    coordinates[offset + 3], coordinates[offset + 4], coordinates[offset + 5],
                    colors[line], ((float) ClientConfig.snapshot().lightOverlayNearLineWidth), camera);
        }
    }

    /** 数字平面朝向镜头时跟随视角旋转；关闭后固定朝北。 */
    private static EnumFacing numberFacing() {
        if (!ClientConfig.rotatesLightOverlayNumbers()) {
            return EnumFacing.NORTH;
        }
        Entity view = Minecraft.getMinecraft().renderViewEntity;
        int horizontalIndex = (int) Math.floor((view == null ? 180.0D : view.rotationYaw) / 90.0D + 0.5D) & 3;
        switch (horizontalIndex) {
            case 0:
                return EnumFacing.SOUTH;
            case 1:
                return EnumFacing.WEST;
            case 2:
                return EnumFacing.NORTH;
            default:
                return EnumFacing.EAST;
        }
    }

    private static void submitNumbers(Pose pose, VertexConsumer buffer, RenderData data, Vec3 camera) {
        EnumFacing facing = numberFacing();
        for (NumberQuad quad : data.numberQuads()) {
            float u = (quad.value() & 3) * NUMBER_TEXTURE_CELL_SIZE;
            float v = (quad.value() >> 2) * NUMBER_TEXTURE_CELL_SIZE;
            float x = (float) (quad.x() - camera.xCoord);
            float y = (float) (quad.y() - camera.yCoord);
            float z = (float) (quad.z() - camera.zCoord);
            float size = quad.size();
            float offset = quad.directionOffset();
            // 数字平面向镜头一侧偏移，避免贴合在方块边缘被遮挡。
            switch (facing) {
                case SOUTH:
                    z -= offset;
                    break;
                case EAST:
                    x -= offset;
                    break;
                case WEST:
                    x += offset;
                    break;
                default:
                    z += offset;
                    break;
            }
            switch (facing) {
                case SOUTH:
                    submitNumberQuad(buffer, quad.color(), x + size, y, z + size,
                            x + size, z, x, z, x, z + size, u, v);
                    break;
                case EAST:
                    submitNumberQuad(buffer, quad.color(), x + size, y, z,
                            x, z, x, z + size, x + size, z + size, u, v);
                    break;
                case WEST:
                    submitNumberQuad(buffer, quad.color(), x, y, z + size,
                            x + size, z + size, x + size, z, x, z, u, v);
                    break;
                default:
                    submitNumberQuad(buffer, quad.color(), x, y, z,
                            x, z + size, x + size, z + size, x + size, z, u, v);
                    break;
            }
        }
    }

    /** 按左上、左下、右下、右上的顺序提交数字四边形。 */
    private static void submitNumberQuad(
            VertexConsumer buffer, int color,
            float topLeftX, float y, float topLeftZ,
            float bottomLeftX, float bottomLeftZ,
            float bottomRightX, float bottomRightZ,
            float topRightX, float topRightZ,
            float u, float v
    ) {
        texturedVertex(buffer, topLeftX, y, topLeftZ, u, v, color);
        texturedVertex(buffer, bottomLeftX, y, bottomLeftZ, u, v + NUMBER_TEXTURE_CELL_SIZE, color);
        texturedVertex(buffer, bottomRightX, y, bottomRightZ,
                u + NUMBER_TEXTURE_CELL_SIZE, v + NUMBER_TEXTURE_CELL_SIZE, color);
        texturedVertex(buffer, topRightX, y, topRightZ,
                u + NUMBER_TEXTURE_CELL_SIZE, v, color);
    }

    private static void texturedVertex(
            VertexConsumer buffer, float x, float y, float z,
            float u, float v, int color
    ) {
        buffer.vertex(null, x, y, z)
                .uv(u, v)
                .uv2(FULL_BRIGHT_LIGHT, FULL_BRIGHT_LIGHT)
                .color((color >> 16) & 0xFF, (color >> 8) & 0xFF,
                        color & 0xFF, (color >>> 24) & 0xFF)
                .endVertex();
    }

    private static void line(
            Pose pose, VertexConsumer buffer,
            double x1, double y1, double z1, double x2, double y2, double z2,
            int color, float lineWidth, Vec3 camera
    ) {
        // 先转换为相机相对坐标，再转为 float，避免远离世界原点时的精度损失。
        double rx1 = x1 - camera.xCoord, ry1 = y1 - camera.yCoord, rz1 = z1 - camera.zCoord;
        double rx2 = x2 - camera.xCoord, ry2 = y2 - camera.yCoord, rz2 = z2 - camera.zCoord;
        if (buffer == null) {
            float width = LineWidthScaler.scale(lineWidth, (float) ClientConfig.snapshot().lightOverlayFarLineWidth,
                    rx1 * rx1 + ry1 * ry1 + rz1 * rz1,
                    rx2 * rx2 + ry2 * ry2 + rz2 * rz2,
                    rx1 * rx2 + ry1 * ry2 + rz1 * rz2);
            GlStateManager.lineWidth(width);
            GL11.glBegin(GL11.GL_LINES);
            GL11.glColor4ub((byte) ((color >> 16) & 0xFF), (byte) ((color >> 8) & 0xFF),
                    (byte) (color & 0xFF), (byte) ((color >>> 24) & 0xFF));
            GL11.glVertex3d(rx1, ry1, rz1);
            GL11.glVertex3d(rx2, ry2, rz2);
            GL11.glEnd();
            return;
        }
        applyColor(buffer.vertex(pose.pose(), (float) rx1, (float) ry1, (float) rz1), color)
                .endVertex();
        applyColor(buffer.vertex(pose.pose(), (float) rx2, (float) ry2, (float) rz2), color)
                .endVertex();
    }

    private static VertexConsumer applyColor(VertexConsumer vertex, int color) {
        return vertex.color((color >> 16) & 0xFF, (color >> 8) & 0xFF,
                color & 0xFF, (color >>> 24) & 0xFF);
    }

    private static final class RenderData {
        private final List<LightOverlayState.Marker> sourceMarkers;
        private final LightOverlayState.DisplayMode displayMode;
        private final double[] coordinates;
        private final int[] colors;
        private final int lineCount;
        private final List<NumberQuad> numberQuads;

        private RenderData(
                List<LightOverlayState.Marker> sourceMarkers, LightOverlayState.DisplayMode displayMode,
                double[] coordinates, int[] colors, int lineCount, List<NumberQuad> numberQuads
        ) {
            this.sourceMarkers = sourceMarkers;
            this.displayMode = displayMode;
            this.coordinates = coordinates;
            this.colors = colors;
            this.lineCount = lineCount;
            this.numberQuads = numberQuads;
        }

        private List<LightOverlayState.Marker> sourceMarkers() { return sourceMarkers; }
        private LightOverlayState.DisplayMode displayMode() { return displayMode; }
        private double[] coordinates() { return coordinates; }
        private int[] colors() { return colors; }
        private int lineCount() { return lineCount; }
        private List<NumberQuad> numberQuads() { return numberQuads; }
    }

    private static final class NumberQuad {
        private final double x;
        private final double y;
        private final double z;
        private final int value;
        private final int color;
        private final float size;
        private final float directionOffset;

        private NumberQuad(double x, double y, double z, int value, int color, float size,
                           float directionOffset) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.value = value;
            this.color = color;
            this.size = size;
            this.directionOffset = directionOffset;
        }

        private double x() { return x; }
        private double y() { return y; }
        private double z() { return z; }
        private int value() { return value; }
        private int color() { return color; }
        private float size() { return size; }
        private float directionOffset() { return directionOffset; }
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

        private RenderData build(
                List<LightOverlayState.Marker> markers, LightOverlayState.DisplayMode displayMode
        ) {
            return new RenderData(
                    markers,
                    displayMode,
                    Arrays.copyOf(coordinates, lineCount * 6),
                    Arrays.copyOf(colors, lineCount),
                    lineCount,
                    Collections.unmodifiableList(new ArrayList<>(numberQuads))
            );
        }
    }

    private enum Pose {
        INSTANCE;

        private Object pose() {
            return null;
        }
    }

    private static final class VertexConsumer {
        private final Tessellator builder;
        private double x;
        private double y;
        private double z;
        private int red;
        private int green;
        private int blue;
        private int alpha;
        private double u;
        private double v;
        private int brightness;
        private boolean textured;
        private boolean lit;

        private VertexConsumer(Tessellator builder) {
            this.builder = builder;
        }

        private VertexConsumer vertex(Object ignored, float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        private VertexConsumer color(int red, int green, int blue, int alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
            return this;
        }

        private VertexConsumer uv(float u, float v) {
            this.u = u;
            this.v = v;
            this.textured = true;
            return this;
        }

        private VertexConsumer uv2(int u, int v) {
            this.brightness = u << 16 | v;
            this.lit = true;
            return this;
        }

        private void endVertex() {
            builder.setColorRGBA(red, green, blue, alpha);
            if (textured) {
                builder.setTextureUV(u, v);
            }
            if (lit) {
                builder.setBrightness(brightness);
            }
            builder.addVertex(x, y, z);
        }
    }

    /** 隔离固定管线调用，避免旧版跨映射时改写 Mojang 的平台辅助类名。 */
    private static final class GlStateManager {
        private enum SourceFactor { SRC_ALPHA, ONE }
        private enum DestFactor { ONE_MINUS_SRC_ALPHA }

        private static void disableTexture() { GL11.glDisable(GL11.GL_TEXTURE_2D); }
        private static void enableTexture() { GL11.glEnable(GL11.GL_TEXTURE_2D); }
        private static void color4f(float red, float green, float blue, float alpha) {
            GL11.glColor4f(red, green, blue, alpha);
        }
        private static void enableBlend() { GL11.glEnable(GL11.GL_BLEND); }
        private static void disableBlend() { GL11.glDisable(GL11.GL_BLEND); }
        private static void blendFunc(SourceFactor source, DestFactor destination) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
        private static void blendFuncSeparate(
                SourceFactor sourceRgb, DestFactor destinationRgb,
                SourceFactor sourceAlpha, DestFactor destinationAlpha
        ) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
        private static void disableDepthTest() { GL11.glDisable(GL11.GL_DEPTH_TEST); }
        private static void enableDepthTest() { GL11.glEnable(GL11.GL_DEPTH_TEST); }
        private static void depthMask(boolean enabled) { GL11.glDepthMask(enabled); }
        private static void disableCull() { GL11.glDisable(GL11.GL_CULL_FACE); }
        private static void enableCull() { GL11.glEnable(GL11.GL_CULL_FACE); }
        private static void lineWidth(float width) { GL11.glLineWidth(width); }
        private static void pushMatrix() { GL11.glPushMatrix(); }
        private static void popMatrix() { GL11.glPopMatrix(); }
        private static void scalef(float x, float y, float z) { GL11.glScalef(x, y, z); }
    }
}
