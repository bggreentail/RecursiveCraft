package dev.recursivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.runtime.RegionService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 选区在世界里的渲染 —— 画法与色值**照搬桌面那份 {@code zifeng_s_custom_skill_tree}**
 * （视频里那套选区的来源，已反汇编核对过）：
 *
 * <ul>
 *   <li>阶段：{@code AFTER_BLOCK_ENTITIES}；</li>
 *   <li>填充：立即模式 {@code Tesselator.begin(QUADS, POSITION_COLOR)}，六个面统一 **alpha 0.35**，
 *       整块内缩 {@code 0.002}（让填充落在边框里侧），画完 {@code BufferUploader.drawWithShader}；</li>
 *   <li>边框：{@code Tesselator.begin(DEBUG_LINES, POSITION_COLOR)} + {@code LevelRenderer.renderLineBox}
 *       **画两圈** —— 外圈用主色、膨胀 {@code 0.002}；内圈是主色提亮 55%，贴精确边界；</li>
 *   <li>★ 边框与填充都 <b>{@code depthMask(false)} + 边框 {@code disableDepthTest()}</b>
 *       → 整个立方体**穿地形可见**（视频里隔着地面也能看到整圈框，就是这么来的）；</li>
 *   <li>★ 填充整段 <b>{@code disableCull()}</b>：六个面在源码里只有一个绕序，靠背面剔除时
 *       从**里面/下面**看过去，那一面正好被判成背面整块消失（实测：站在选区下面抬头看不到顶面）；</li>
 *   <li>着色器统一 {@code RenderSystem.setShader(GameRenderer::getPositionColorShader)}，
 *       不碰自定义 RenderType（也就不会踩上一版那个 {@code Not building!}）。</li>
 * </ul>
 *
 * <p>世界里**不画文字**：那份参考实现里也没有（它的字都在 HUD 上）；本模组同理，
 * 信息全部交给屏幕下方那条 AE 提示条（见 {@link RegionHintOverlay}）。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class RegionRenderer {
    /** 填充 alpha 与内缩量：照参考实现（0.35 / 0.002）。 */
    private static final float FILL_ALPHA = 0.35F;
    private static final double FILL_INSET = 0.002;
    /** 边框外圈的膨胀量（参考实现同样是 0.002）。 */
    private static final double LINE_INFLATE = 0.002;
    /** 内圈亮线 = 主色往白提亮的比例（参考实现 0.78,0.6,0.1 → 1.0,0.92,0.45 ≈ 0.55）。 */
    private static final float LINE_LIGHTEN = 0.55F;
    /**
     * 准星对准时填充往白提亮的比例，以及**边框整圈转白**。
     *
     * <p>设计稿口径是「鼠标对准选区 → 变白反馈」：只把填充提亮 0.45 在浅色类型（挖掘区那种橙）
     * 上几乎看不出来（实测就是"这反馈怎么不见了"），所以边框直接给纯白、填充提到 0.75。
     */
    private static final float AIM_FILL_LIGHTEN = 0.75F;
    /** 对准时的边框色（纯白）。 */
    private static final int AIM_LINE = 0xFFFFFFFF;
    /** 面大字的颜色：常态纯白 + 投影；对准时面被提亮成白，字改深色（白底白字会直接消失）。 */
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int AIM_TEXT_COLOR = 0xFF413F54;

    private static final float DISABLED_FILL_ALPHA = 0.12F;
    private static final float DISABLED_LINE_ALPHA = 0.35F;

    private RegionRenderer() {
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        RegionClientState.updateAim();
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        // ★ 六面填充要关背面剔除：每个面在源码里只写了一个绕序，开着剔除时从选区内侧

        // 「从下往上看不到顶面」。参考实现同样不裁背光面（规范 03 的双面选区渲染）。
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        Tesselator tessellator = Tesselator.getInstance();

        if (ProjectionClientState.selecting) {
            BlockPos a=ProjectionClientState.pointA, b=ProjectionClientState.pointB;
            if (a!=null && b==null) b=ProjectionTargeting.selectionCursor(mc);
            if (b!=null && a==null) a=ProjectionTargeting.selectionCursor(mc);
            if(a!=null && b!=null) {
                AABB box=new AABB(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()),
                        Math.max(a.getX(),b.getX())+1,Math.max(a.getY(),b.getY())+1,Math.max(a.getZ(),b.getZ())+1);
                int color=0xFF427CFF;
                drawBox(tessellator,pose,box,color,color,lighten(color,LINE_LIGHTEN),FILL_ALPHA,1F);
            }
        }
        // ① 已确定的玩家级选区：填充 + 双线边框。

        //   「选时间选区时会显示所有已有选区」是反例）。要看全部，用
        //   `/recursivecraft showregions` —— 那条开关对**所有类别**一起放开。
        boolean terminalMode = RegionClientState.isDemagnetSelecting() || RegionClientState.isAccelSelecting();
        if (!terminalMode || RegionClientState.showAll()) {
            for (int index = 0; index < RegionClientState.regions().size(); index++) {
                RegionService.Region region = RegionClientState.regions().get(index);
                boolean aimed = index == RegionClientState.aimIndex();
                int color = region.type().color();
                int fill = aimed ? lighten(color, AIM_FILL_LIGHTEN) : color;
                int outer = aimed ? AIM_LINE : color;
                int inner = aimed ? AIM_LINE : lighten(color, LINE_LIGHTEN);
                drawBox(tessellator, pose, region.box(), fill, outer, inner, FILL_ALPHA, 1F);
            }
        }

        // ② 磁铁禁区（网络链接器升级里的「消磁区域」）：同一套边框画法，颜色粉红。
        // ★ **只在消磁选区模式里画**：那是设置里的常驻数据，日常在世界上一直挂着粉红框会烦

        if (RegionClientState.isDemagnetSelecting() || RegionClientState.showAll()
                || RegionClientState.isManaging("demagnet")) {
            for (int index = 0; index < RegionClientState.magnetZones().size(); index++) {
                RegionClientState.Zone zone = RegionClientState.magnetZones().get(index);
                boolean aimed = index == RegionClientState.magnetAimIndex();
                int color = zone.region().type().color();
                int fill = aimed ? lighten(color, AIM_FILL_LIGHTEN) : color;
                int outer = aimed ? AIM_LINE : color;
                int inner = aimed ? AIM_LINE : lighten(color, LINE_LIGHTEN);
                // 关停的照样画，只是淡一档（与加速选区同口径）
                drawBox(tessellator, pose, zone.region().box(), fill, outer, inner,
                        zone.enabled() ? FILL_ALPHA : DISABLED_FILL_ALPHA,
                        zone.enabled() ? 1F : DISABLED_LINE_ALPHA);
            }
        }

        // ②b 加速选区（时间瓶升级里的「加速选区」）：同一套画法，颜色浅绿；
        //     同样**只在选区模式里画**（常驻挂一圈绿框会烦，口径与磁铁禁区一致）。
        if (RegionClientState.isAccelSelecting() || RegionClientState.showAll()
                || RegionClientState.isManaging("accel_region")) {
            for (int index = 0; index < RegionClientState.accelZones().size(); index++) {
                RegionClientState.Zone zone = RegionClientState.accelZones().get(index);
                boolean aimed = index == RegionClientState.accelAimIndex();
                int color = zone.region().type().color();
                int fill = aimed ? lighten(color, AIM_FILL_LIGHTEN) : color;
                int outer = aimed ? AIM_LINE : color;
                int inner = aimed ? AIM_LINE : lighten(color, LINE_LIGHTEN);
                // 关停的照样画，只是淡一档（仍可瞄准：中键设置面板能把它们重新打开）
                float fillAlpha = zone.enabled() ? FILL_ALPHA : DISABLED_FILL_ALPHA;
                float lineAlpha = zone.enabled() ? 1F : DISABLED_LINE_ALPHA;
                drawBox(tessellator, pose, zone.region().box(), fill, outer, inner, fillAlpha, lineAlpha);
            }
        }
        if (RegionClientState.isMiningSelecting() || RegionClientState.showAll()
                || RegionClientState.isManaging("mining_region")) {
            for (int index = 0; index < RegionClientState.miningZones().size(); index++) {
                RegionClientState.Zone zone = RegionClientState.miningZones().get(index);
                boolean aimed = index == RegionClientState.miningAimIndex();
                int color = zone.region().type().color();
                int fill = aimed ? lighten(color, AIM_FILL_LIGHTEN) : color;
                int outer = aimed ? AIM_LINE : color;
                int inner = aimed ? AIM_LINE : lighten(color, LINE_LIGHTEN);
                // 关停的照样画，只是淡一档（仍可瞄准：中键设置面板能把它们重新打开）
                float fillAlpha = zone.enabled() ? FILL_ALPHA : DISABLED_FILL_ALPHA;
                float lineAlpha = zone.enabled() ? 1F : DISABLED_LINE_ALPHA;
                drawBox(tessellator, pose, zone.region().box(), fill, outer, inner, fillAlpha, lineAlpha);
            }
        }

        // ③ 框选预览（客户端本地，不落盘）：只在**真的开始框了**之后画
        BlockPos[] preview = RegionClientState.previewActive()
                ? RegionClientState.previewCorners() : null;
        if (preview != null) {
            BlockPos previewA = preview[0];
            BlockPos previewB = preview[1];
            AABB box = new AABB(
                    Math.min(previewA.getX(), previewB.getX()),
                    Math.min(previewA.getY(), previewB.getY()),
                    Math.min(previewA.getZ(), previewB.getZ()),
                    Math.max(previewA.getX(), previewB.getX()) + 1.0,
                    Math.max(previewA.getY(), previewB.getY()) + 1.0,
                    Math.max(previewA.getZ(), previewB.getZ()) + 1.0);
            // 预览用 previewType：木棍流程 = 当前类型，磁铁禁区流程 = 粉红
            int color = RegionClientState.previewType().color();
            // **和已建好的选区完全同款**：一样有半透明填充 + 一样的双线边框

            drawBox(tessellator, pose, box, color, color, lighten(color, LINE_LIGHTEN), FILL_ALPHA, 1F);
        }

        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    /**
     * 一个选区：先铺六面填充，再画两圈边框。
     *
     * <p>边框走 {@code DEBUG_LINES} + 关深度测试 → 整圈框穿地形可见（参考实现口径）。
     */
    private static void drawBox(Tesselator tessellator, PoseStack pose, AABB box,
                                int fillColor, int outerColor, int innerColor,
                                float fillAlpha, float lineAlpha) {
        AABB filled = box.inflate(-FILL_INSET);
        BufferBuilder quads = tessellator.begin(VertexFormat.Mode.QUADS,
                DefaultVertexFormat.POSITION_COLOR);
        faces(quads, pose.last().pose(), filled, fillColor, fillAlpha);
        BufferUploader.drawWithShader(quads.buildOrThrow());

        outline(tessellator, pose, box, outerColor, innerColor, lineAlpha);
    }

    /** 双线边框：外圈膨胀一点、内圈贴边；关深度测试，整圈都看得见。 */
    private static void outline(Tesselator tessellator, PoseStack pose, AABB box,
                                int outerColor, int innerColor, float alpha) {
        RenderSystem.disableDepthTest();
        BufferBuilder lines = tessellator.begin(VertexFormat.Mode.DEBUG_LINES,
                DefaultVertexFormat.POSITION_COLOR);
        float[] outer = rgb(outerColor);
        float[] inner = rgb(innerColor);
        AABB expanded = box.inflate(LINE_INFLATE);
        LevelRenderer.renderLineBox(pose, lines, expanded.minX, expanded.minY, expanded.minZ,
                expanded.maxX, expanded.maxY, expanded.maxZ, outer[0], outer[1], outer[2], alpha);
        LevelRenderer.renderLineBox(pose, lines, box.minX, box.minY, box.minZ,
                box.maxX, box.maxY, box.maxZ, inner[0], inner[1], inner[2], alpha);
        BufferUploader.drawWithShader(lines.buildOrThrow());
        RenderSystem.enableDepthTest();
    }

    /** 六个面（半开区间：AABB 的 max 已经是「最后一格 +1」，直接用）。 */
    static void faces(BufferBuilder out, org.joml.Matrix4f matrix, AABB box,
                              int color, float alpha) {
        float[] c = rgb(color);
        double x0 = box.minX, y0 = box.minY, z0 = box.minZ;
        double x1 = box.maxX, y1 = box.maxY, z1 = box.maxZ;
        quad(out, matrix, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, c, alpha);
        quad(out, matrix, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, c, alpha);
        quad(out, matrix, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, c, alpha);
        quad(out, matrix, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, c, alpha);
        quad(out, matrix, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, c, alpha);
        quad(out, matrix, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, c, alpha);
    }

    private static void quad(BufferBuilder out, org.joml.Matrix4f matrix,
                             double ax, double ay, double az, double bx, double by, double bz,
                             double cx, double cy, double cz, double dx, double dy, double dz,
                             float[] rgb, float alpha) {
        vertex(out, matrix, ax, ay, az, rgb, alpha);
        vertex(out, matrix, bx, by, bz, rgb, alpha);
        vertex(out, matrix, cx, cy, cz, rgb, alpha);
        vertex(out, matrix, dx, dy, dz, rgb, alpha);
    }

    private static void vertex(BufferBuilder out, org.joml.Matrix4f matrix,
                               double x, double y, double z, float[] rgb, float alpha) {
        out.addVertex(matrix, (float) x, (float) y, (float) z)
                .setColor(rgb[0], rgb[1], rgb[2], alpha);
    }

    private static float[] rgb(int argb) {
        return new float[]{((argb >> 16) & 0xFF) / 255F,
                ((argb >> 8) & 0xFF) / 255F, (argb & 0xFF) / 255F};
    }

    private static int lighten(int argb, float amount) {
        int r = Math.round(((argb >> 16) & 0xFF) + (255 - ((argb >> 16) & 0xFF)) * amount);
        int g = Math.round(((argb >> 8) & 0xFF) + (255 - ((argb >> 8) & 0xFF)) * amount);
        int b = Math.round((argb & 0xFF) + (255 - (argb & 0xFF)) * amount);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
