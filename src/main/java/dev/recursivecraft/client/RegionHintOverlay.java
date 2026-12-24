package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * 选区系统的**屏幕下方**提示条。
 *
 * <p>画法与顶部那份 {@code OperationFeedback} 共用 {@link AeUi#hintPanel}：
 * AE 浅色面板 + 左侧状态色块 + 标题行 + 正文行，位置在屏幕下方（设计稿第四节），
 * 色块跟选区类型色走（挖掘区橙 / 隔离区红 / 操作区青 / 磁铁禁区粉红 / 结果绿红）。
 *
 * <p>显示顺序：对准的选区 &gt; 手持木棍的选区模式 &gt; 上一条结果；三者都不满足就不画。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class RegionHintOverlay {
    /** 底边距屏幕底 44px：物品栏 22 + 8 间距 + 14 余量。 */
    private static final int BOTTOM_MARGIN = 44;
    private static final int HEIGHT = 34;
    private static final int MIN_WIDTH = 160;
    private static final int MAX_WIDTH = 360;
    /** 文字左边距：让开面板内亮线 1px + 色块外框 7px + 间隔 → 16。 */
    private static final int TEXT_LEFT = 16;
    /** 右侧同样留白：左右对称，长文案可用宽度就是 width - 32。 */
    private static final int TEXT_RIGHT = 16;

    private RegionHintOverlay() {
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && !mc.options.hideGui) {
            render(event.getGuiGraphics());
        }
    }

    @SubscribeEvent
    public static void screen(ScreenEvent.Render.Post event) {
        render(event.getGuiGraphics());
    }

    private static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        RegionClientState.Hint hint = MossBusLinkClient.hint();
        if(hint==null)hint=RegionClientState.hint();
        if (hint == null) return;
        draw(graphics,mc.font,hint);
    }
    static void draw(GuiGraphics graphics,net.minecraft.client.gui.Font font,RegionClientState.Hint hint){
        int bodyWidth = font.width(hint.body());
        int titleWidth = font.width(hint.title()) + TEXT_LEFT - 4;
        int width = Math.max(MIN_WIDTH,
                Math.min(MAX_WIDTH, Math.max(bodyWidth, titleWidth) + TEXT_LEFT + TEXT_RIGHT));
        width=Math.min(width,Math.max(48,graphics.guiWidth()-16));
        int x = (graphics.guiWidth() - width) / 2;
        int y = graphics.guiHeight() - BOTTOM_MARGIN - HEIGHT;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 2000);
        AeUi.hintPanel(graphics, x, y, width, HEIGHT, 0xFF000000 | (hint.accent() & 0xFFFFFF));
        graphics.drawString(font, font.plainSubstrByWidth(hint.title(),width-TEXT_LEFT-TEXT_RIGHT), x + TEXT_LEFT, y + 6, AeUi.TEXT, false);
        graphics.drawString(font, font.plainSubstrByWidth(hint.body(),width-TEXT_LEFT-TEXT_RIGHT), x + TEXT_LEFT, y + 19, AeUi.MUTED, false);
        graphics.pose().popPose();
    }
}
