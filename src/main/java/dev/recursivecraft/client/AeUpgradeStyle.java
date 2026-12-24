package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** Shared AE-style pixels for every terminal upgrade page and its controls. */
final class AeUpgradeStyle {
    static final int PANEL = 0xffcccdd7;
    static final int TEXT = 0xff44465c;
    static final int MUTED = 0xff676b82;
    static final int LIGHT = 0xfff1f0f6;
    static final int DARK = 0xff575a70;
    static final int SLOT = 0xffaeb0c5;
    static final int SLOT_EDGE = 0xffececf5;
    static final int INSET = 0xff969ab1;
    static final int BUTTON = 0xff999db5;
    static final int BUTTON_LIGHT = 0xffb8bace;
    static final int ACCENT = 0xff9bd7ff;

    private AeUpgradeStyle() {}

    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x+w, y+h, PANEL);
        g.fill(x, y, x+w, y+1, LIGHT);
        g.fill(x, y, x+1, y+h, LIGHT);
        g.fill(x, y+h-1, x+w, y+h, DARK);
        g.fill(x+w-1, y, x+w, y+h, DARK);
    }

    /** Legacy screens only; new drawing uses AeUi.button and AeUi.buttonText. */
    @Deprecated
    static void button(GuiGraphics g, int x, int y, int w, int h, boolean hover) {
        g.fill(x, y, x+w, y+h, DARK);
        g.fill(x+1, y+1, x+w-1, y+h-1, BUTTON_LIGHT);
        g.fill(x+2, y+2, x+w-2, y+h-2, hover ? 0xffb1b6ce : BUTTON);
        g.fill(x+2, y+2, x+w-2, y+3, hover ? LIGHT : 0xffc4c6d7);
    }

    static void slot(GuiGraphics g, int x, int y) {
        g.fill(x, y, x+18, y+18, SLOT_EDGE);
        g.fill(x+1, y+1, x+17, y+17, SLOT);
        g.fill(x+1, y+1, x+17, y+2, INSET);
        g.fill(x+1, y+1, x+2, y+17, INSET);
    }

    /**
     * 每行填充区的像素宽度（18px 基准）。直接量自资源蜜蜂的 {@code breeding_chamber.png}：
     * 它的升级槽是一个四角阶梯切角的**八边形**（行 0~1 / 16~17 只有边框，中间最宽 12px）。
     */
    private static final int[] HEX_FILL = {0, 0, 2, 6, 10, 12, 12, 12, 12, 12, 12, 12, 12, 10, 6, 2, 0, 0};
    /** {@link #HEX_FILL} 对应的基准边长。 */
    private static final int HEX_BASE = HEX_FILL.length;

    /**
     * 「蜂窝」槽 —— 资源蜜蜂那套八边形升级槽，用于原版升级位与资源离心机的输入位。
     *
     * <p>形状照 PB 的 {@code breeding_chamber.png} 逐行复刻（纯程序绘制，不引贴图），配色沿用本模组
     * 现有槽位口径，所以放进任何界面都不会突兀。任意 {@code size} 按比例缩放，{@code size == 18}
     * 时与 PB 原版逐像素一致。
     */
    static void hexSlot(GuiGraphics g, int x, int y, int size) {
        if (size <= 0) return;
        float k = size / (float) HEX_BASE;
        for (int row = 0; row < size; row++) {
            int line = y + row;
            int source = Math.min(HEX_BASE - 1, (int) (row / k));
            g.fill(x, line, x + size, line + 1, DARK);
            if (size > 2) g.fill(x + 1, line, x + size - 1, line + 1, SLOT_EDGE);
            int width = Math.max(0, Math.round(HEX_FILL[source] * k));
            if (width > 0) g.fill(x + (size - width) / 2, line, x + (size + width) / 2, line + 1, SLOT);
        }
    }

    static void inset(GuiGraphics g, int x, int y, int w, int h, boolean focused) {
        g.fill(x, y, x+w, y+h, SLOT_EDGE);
        g.fill(x, y, x+w-1, y+h-1, DARK);
        g.fill(x+1, y+1, x+w-1, y+h-1, focused ? 0xffb6bbd0 : 0xffa5a8bf);
    }

    /** 开关像素宽度（轨道 + 间隙 + 四字标签），供调用方预留矩形。 */
    static final int TOGGLE_TRACK = 22, TOGGLE_GAP = 5, TOGGLE_KNOB = 12;

    static void toggle(GuiGraphics g, int x, int y, int h, String label, boolean on, boolean hover) {
        toggle(g, x, y, h, label, on, hover, 1f);
    }

    /**
     * 缩放变体：轨道 / 把手 / 文字整体按 {@code scale} 等比放大。
     *
     * <p>原生界面（升级终端等）用 1:1 版本；采用设计稿整体缩放的界面（如蜜蜂基因工厂）传自己的
     * 缩放系数，就能复用同一套开关像素而不是另画一份。{@code scale == 1} 时与原生版本逐像素一致。
     */
    static void toggle(GuiGraphics g, int x, int y, int h, String label, boolean on, boolean hover, float scale) {
        if (scale == 1f) {
            int top = y+(h-12)/2;
            g.fill(x, top+1, x+22, top+11, DARK);
            g.fill(x+1, top+2, x+21, top+10, on ? ACCENT : 0xff777d98);
            if (on) g.fill(x+4, top+4, x+5, top+8, LIGHT);
            int knob = AeUi.toggleKnobX(x, 11, on, hover, 1f);
            button(g, knob, top, 12, 12, false);
            g.drawString(Minecraft.getInstance().font, label, x+27, y+(h-8)/2, TEXT, false);
            return;
        }
        int track=Math.max(4,Math.round(TOGGLE_TRACK*scale)), box=Math.max(3,Math.round(TOGGLE_KNOB*scale));
        int top=y+(h-box)/2;
        g.fill(x, top+1, x+track, top+box-1, DARK);
        g.fill(x+1, top+2, x+track-1, top+box-2, on ? ACCENT : 0xff777d98);
        if (on) {
            int barX=x+Math.max(1,Math.round(4*scale)), barY=top+Math.max(1,Math.round(4*scale));
            g.fill(barX, barY, barX+Math.max(1,Math.round(scale)), barY+Math.max(1,Math.round(4*scale)), LIGHT);
        }
        button(g, AeUi.toggleKnobX(x, Math.max(1, track-box), on, hover, scale), top, box, box, false);
        float textScale=Math.max(scale, .60f);
        g.pose().pushPose();
        g.pose().translate(x+track+Math.max(1,Math.round(TOGGLE_GAP*scale)), y+(h-8*textScale)/2f, 0);
        g.pose().scale(textScale, textScale, 1);
        g.drawString(Minecraft.getInstance().font, label, 0, 0, TEXT, false);
        g.pose().popPose();
    }

    /**
     * 水平进度 / 拖动轨道：与升级终端「经验条」「时间加速条」同一套像素
     * （内凹轨道 + 亮蓝填充 + AE 按钮把手）。
     *
     * @param knobX  把手左边缘的屏幕 X（由调用方按数值换算）
     * @param trackH 轨道像素高度（原生界面 5）
     * The thumb profile and dimensions are shared with all current numerical sliders.
     */
    static void sliderTrack(GuiGraphics g, int x, int y, int width, int knobX,
                            int trackH, boolean hover) {
        inset(g, x, y, width, trackH, false);
        g.fill(x+1, y+1, Math.min(x+width-1, knobX+AeUi.SLIDER_KNOB_WIDTH/2), y+trackH-1, ACCENT);
        AeUi.sliderKnob(g, knobX, AeScaleSlider.knobY(y,trackH), hover, true);
    }

    static void returnTab(GuiGraphics g, int x, int y, boolean hover) {
        button(g,x,y,20,20,hover);
        // Native-sized return arrow; sidebar item artwork is deliberately untouched.
        g.fill(x+6,y+7,x+14,y+10,LIGHT);
        g.fill(x+11,y+9,x+14,y+14,LIGHT);
        g.fill(x+6,y+12,x+13,y+14,LIGHT);
        g.fill(x+5,y+6,x+7,y+11,LIGHT);
        g.fill(x+4,y+7,x+6,y+10,LIGHT);
    }
}
