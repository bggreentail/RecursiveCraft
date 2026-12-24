package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Consistent AE-style graduation marks below a recessed slider track. */
final class AeScaleSlider {
    private AeScaleSlider() { }

    static int travel(int width) {
        return Math.max(1, width - AeUi.SLIDER_KNOB_WIDTH);
    }

    /** Left edge of the thumb; the complete thumb stays inside the track. */
    static int thumb(int x, int width, double progress) {
        return x + (int) Math.round(Math.clamp(progress, 0d, 1d) * travel(width));
    }

    /** Mouse coordinate addresses the thumb's centre, including at both endpoints. */
    static double ratio(double mouseX, int x, int width) {
        return Math.clamp((mouseX - x - AeUi.SLIDER_KNOB_WIDTH / 2d) / travel(width), 0d, 1d);
    }

    /** Centre a thumb on an existing track; even track heights round by half a pixel. */
    static int knobY(int trackY, int trackHeight) {
        return trackY - (AeUi.SLIDER_KNOB_HEIGHT - trackHeight) / 2;
    }

    // Choose real detents, never invented intermediate values. Keep both end caps.
    static int tickIntervals(int width, int divisions) {
        int count = Math.max(1, divisions);
        int span = travel(width);
        int stride = Math.max(1, (int)Math.ceil(9d * count / span));
        return Math.max(1, count / stride);
    }

    static void ticks(GuiGraphics g, int x, int y, int width, int divisions) {
        int count = Math.max(1, divisions);
        int start = x + AeUi.SLIDER_KNOB_WIDTH / 2;
        int span = travel(width);
        int intervals = tickIntervals(width, count);
        for (int mark=0; mark<=intervals; mark++) {
            int i = (int)Math.round((double)mark * count / intervals);
            int at = start + (int) Math.round((double)i * span / count);
            int length = i == 0 || i == count ? 5 : 3;
            g.fill(at, y + 5, at + 1, y + 5 + length, AeUpgradeStyle.MUTED);
        }
    }
}
