package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 面板里标记的机器，在**世界里描边发光**（穿墙可见）。
 *
 * <p>复用 ME 物品探测器那套穿墙线条（{@link DetectorRenderTypes#THROUGH_WALL_LINES}），
 * 不新造渲染层：颜色沿用面板里的语义 —— 发电绿、耗电红。
 */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class PowerInfoOverlay {
    private static final int GENERATOR = 0xFF35B875;
    private static final int CONSUMER = 0xFFD84F58;
    /** 线段比方块面再外扩一点，贴在地形上不会闪。 */
    private static final float GROW = 0.004F;

    private PowerInfoOverlay() {
    }

    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft minecraft = Minecraft.getInstance();
        // 标记是常驻的（关掉面板也照样发光），但换维度 / 换世界就作废
        PowerInfoPanel.pruneMarks(minecraft);
        Set<Long> marked = PowerInfoPanel.markedPositions();
        if (marked.isEmpty()) return;
        if (minecraft.level == null) return;
        var camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource source = minecraft.renderBuffers().bufferSource();
        RenderType layer = DetectorRenderTypes.THROUGH_WALL_LINES;
        VertexConsumer lines = source.getBuffer(layer);
        pose.pushPose();
        for (long key : marked) {
            BlockPos pos = BlockPos.of(key);
            if (!minecraft.level.hasChunkAt(pos)) continue;
            int color = markedColor(key);
            box(lines, pose, camera.x, camera.y, camera.z, pos, color);
        }
        source.endBatch(layer);
        pose.popPose();
    }

    private static int markedColor(long key) {
        // 颜色只表达"发电 / 耗电"，由面板在标记时写进一个静态表（这里查不到就按耗电色画）
        return PowerInfoPanel.markKind(key) == 0 ? GENERATOR : CONSUMER;
    }

    private static void box(VertexConsumer out, PoseStack pose, double cx, double cy, double cz,
                            BlockPos pos, int color) {
        float x0 = (float) (pos.getX() - cx) - GROW, y0 = (float) (pos.getY() - cy) - GROW;
        float z0 = (float) (pos.getZ() - cz) - GROW;
        float x1 = x0 + 1 + GROW * 2, y1 = y0 + 1 + GROW * 2, z1 = z0 + 1 + GROW * 2;
        // 12 条棱：8 个顶点两两相连
        edge(out, pose, x0, y0, z0, x1, y0, z0, color);
        edge(out, pose, x1, y0, z0, x1, y0, z1, color);
        edge(out, pose, x1, y0, z1, x0, y0, z1, color);
        edge(out, pose, x0, y0, z1, x0, y0, z0, color);
        edge(out, pose, x0, y1, z0, x1, y1, z0, color);
        edge(out, pose, x1, y1, z0, x1, y1, z1, color);
        edge(out, pose, x1, y1, z1, x0, y1, z1, color);
        edge(out, pose, x0, y1, z1, x0, y1, z0, color);
        edge(out, pose, x0, y0, z0, x0, y1, z0, color);
        edge(out, pose, x1, y0, z0, x1, y1, z0, color);
        edge(out, pose, x1, y0, z1, x1, y1, z1, color);
        edge(out, pose, x0, y0, z1, x0, y1, z1, color);
    }

    private static void edge(VertexConsumer out, PoseStack pose,
                             float x0, float y0, float z0, float x1, float y1, float z1, int color) {
        float nx = x1 - x0, ny = y1 - y0, nz = z1 - z0;
        out.addVertex(pose.last(), x0, y0, z0).setColor(color).setNormal(pose.last(), nx, ny, nz);
        out.addVertex(pose.last(), x1, y1, z1).setColor(color).setNormal(pose.last(), nx, ny, nz);
    }
}
