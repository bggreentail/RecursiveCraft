package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * 机器界面上「能量 / 流体」量槽的统一外观：凹槽外框 + 刻度 + 带光泽的分段填充 + 液面。
 *
 * <p>原来各界面各写一份（自动农场 / 采矿机 / 刷怪笼三份几乎相同的实现），现在集中到这里，
 * 保证同一种量槽在所有机器上长得一样，也便于一次调好看。</p>
 *
 * <p>纯程序绘制、不依赖贴图：任何宽度/高度都能用，槽位数量由高度推导（见 {@link #segments}）。</p>
 */
final class AeMeterStyle {
    private AeMeterStyle() { }

    /** 外框。 */
    private static final int FRAME = 0xFF565B74;
    /** 凹槽底色。 */
    private static final int RECESS = 0xFF3E4256;
    /** 凹槽内的暗部（左上内阴影）。 */
    private static final int RECESS_DARK = 0xFF31354A;
    /** 刻度线。 */
    private static final int TICK = 0xFF525670;
    /** 空槽分段（明暗交替，避免糊成一根柱子）。 */
    private static final int EMPTY_A = 0xFF4A4E63;
    private static final int EMPTY_B = 0xFF575B72;
    /** 能量槽配色：FE 暖橙、AE 紫（原来 FE 用的粉紫和 AE 太接近，一眼分不出）。 */
    static final int ENERGY_FE = 0xFFE0913A;
    static final int ENERGY_AE = 0xFF9B59D0;
    static final int FLUID_WATER = 0xFF2F83D0;
    /** 高光。 */
    private static final int SHINE = 0x40FFFFFF;
    private static final int FRAME_HIGHLIGHT = 0xFFF1F2F6;

    /** 分段能量槽：progress 会夹到 0~1，填充自下而上。 */
    static void gauge(GuiGraphics graphics, int x, int y, int width, int height,
                      float progress, int fillColor) {
        try (var layoutScope = MachineLayoutCapture.part(graphics,"gauge","能量 / 流体量槽",x,y,width,height)) {
        float ratio = Mth.clamp(progress, 0F, 1F);
        frame(graphics, x, y, width, height);
        ticks(graphics, x, y, width, height);
        int left = x + 2;
        int right = x + width - 2;
        int top = y + 2;
        int bottom = y + height - 2;
        int innerHeight = Math.max(1, bottom - top);
        int segments = segments(innerHeight);
        int filled = Math.round(segments * ratio);
        for (int segment = 0; segment < segments; segment++) {
            int segmentTop = bottom - (segment + 1) * innerHeight / segments;
            int segmentBottom = bottom - segment * innerHeight / segments;
            if (segmentBottom - segmentTop <= 1) continue;
            boolean on = segment < filled;
            int color = on ? fillColor : (segment & 1) == 0 ? EMPTY_A : EMPTY_B;
            graphics.fill(left, segmentTop + (segment == segments - 1 ? 0 : 1),
                    right, segmentBottom - (segment == 0 ? 0 : 1), color);
            if (on) {
                // 每格顶部一条高光；最上面那一格再亮一档，读起来像「实时液位」
                int cap = lighten(fillColor, segment == filled - 1 ? 0.5F : 0.24F);
                graphics.fill(left, segmentTop + (segment == segments - 1 ? 1 : 2),
                        right, segmentTop + (segment == segments - 1 ? 2 : 3), cap);
            }
        }
        graphics.fill(left + 1, top, left + 2, bottom, SHINE);   // 左侧玻璃反光
    
        }
    }

    /**
     * 横向量槽：卡片里那排「标签 + 窄条 + 数值」用的就是它。
     *
     * <p>剖面来自 AE 机器卡片的横条：面 {@link AeUi#SUNK} 外一圈 {@link AeUi#FACE}，
     * 填充内缩 1px、自左向右。竖槽那套分段光泽条在这里太吵（8px 高的横条塞不下刻度）。
     */
    static void hBar(GuiGraphics graphics, int x, int y, int width, int height,
                     float progress, int fillColor) {
        try (var layoutScope = MachineLayoutCapture.part(graphics,"gauge","能量 / 流体量槽",x,y,width,height)) {
        float ratio = Mth.clamp(progress, 0F, 1F);
        graphics.fill(x, y, x + width, y + height, AeUi.SUNK);
        graphics.fill(x, y, x + width, y + 1, AeUi.FACE);
        graphics.fill(x, y + height - 1, x + width, y + height, AeUi.FACE);
        graphics.fill(x, y, x + 1, y + height, AeUi.FACE);
        graphics.fill(x + width - 1, y, x + width, y + height, AeUi.FACE);
        int fill = Math.round((width - 2) * ratio);
        if (fill > 0) {
            graphics.fill(x + 1, y + 1, x + 1 + fill, y + height - 1, fillColor);
        }
    
        }
    }

    /** 流体槽：玻璃筒 + 液面高光 + 底部渐深，progress 同样自下而上。 */
    static void fluidTank(GuiGraphics graphics, int x, int y, int width, int height,
                          float progress, int color) {
        try (var layoutScope = MachineLayoutCapture.part(graphics,"gauge","能量 / 流体量槽",x,y,width,height)) {
        float ratio = Mth.clamp(progress, 0F, 1F);
        frame(graphics, x, y, width, height);
        int left = x + 2;
        int right = x + width - 2;
        int top = y + 2;
        int bottom = y + height - 2;
        int innerHeight = Math.max(1, bottom - top);
        int fill = Math.round(innerHeight * ratio);
        if (fill > 0) {
            int surface = bottom - fill;
            graphics.fill(left, surface, right, bottom, color);
            if (fill >= 2) {
                graphics.fill(left, surface, right, surface + 1, lighten(color, 0.6F));
                graphics.fill(left, surface + 1, right, surface + 3, lighten(color, 0.3F));
            }
            if (fill >= 6) {
                graphics.fill(left, bottom - fill / 3, right, bottom, 0x26000000);
            }
        }
        ticks(graphics, x, y, width, height);
        graphics.fill(left + 2, top, left + 3, bottom, SHINE);   // 玻璃反光贯穿整筒
    
        }
    }

    /** 每 6 像素一段，4~12 段；短槽也能看出分段，长槽不至于太密。 */
    private static int segments(int innerHeight) {
        return Mth.clamp(Math.round(innerHeight / 6F), 4, 12);
    }

    private static void frame(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, FRAME);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, RECESS);
        graphics.fill(x + 1, y + 1, x + 2, y + height - 1, RECESS_DARK);   // 左上内阴影
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, RECESS_DARK);
        graphics.fill(x + width - 2, y + height - 2, x + width - 1, y + height - 1,
                FRAME_HIGHLIGHT);                                          // 右下亮边
    }

    /** 25 / 50 / 75% 三条刻度；画在填充之前，所以满的那部分会盖住它。 */
    private static void ticks(GuiGraphics graphics, int x, int y, int width, int height) {
        int top = y + 2;
        int bottom = y + height - 2;
        for (int mark = 1; mark <= 3; mark++) {
            int line = bottom - (bottom - top) * mark / 4;
            graphics.fill(x + 2, line, x + width - 2, line + 1, TICK);
        }
    }

    /** 朝白色方向提亮，用于填充的高光。 */
    private static int lighten(int argb, float amount) {
        int alpha = (argb >>> 24) & 0xFF;
        int red = (argb >> 16) & 0xFF;
        int green = (argb >> 8) & 0xFF;
        int blue = argb & 0xFF;
        red += Math.round((255 - red) * amount);
        green += Math.round((255 - green) * amount);
        blue += Math.round((255 - blue) * amount);
        return (alpha << 24)
                | (Mth.clamp(red, 0, 255) << 16)
                | (Mth.clamp(green, 0, 255) << 8)
                | Mth.clamp(blue, 0, 255);
    }
}
