package dev.recursivecraft.client;

import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import static dev.recursivecraft.client.InferencePanelLayout.*;

/** Continuous native AE resource slots; no separate card or quantity row per item. */
final class InferenceInventoryUi {
    private InferenceInventoryUi() { }

    static void frame(GuiGraphics g, int visibleCount) {
        AeUi.wellFrame(g, WELL.x(), WELL.y(), WELL.width(), WELL.height());
        var frame = inventoryFrame(visibleCount);
        if (frame.width() == 0) return;
        g.fill(frame.x(), frame.y(), frame.x() + frame.width(), frame.y() + frame.height(), AeUi.HILITE);
        g.fill(frame.x() + 1, frame.y() + 1, frame.x() + frame.width() - 1,
                frame.y() + frame.height() - 1, AeUi.PANEL);
    }

    static void slot(GuiGraphics g, Rect cell) {
        AeUi.slotFrame(g, cell.x(), cell.y(), AeUi.PANEL);
    }

    static void hover(GuiGraphics g, Rect cell) {
        g.renderOutline(cell.x(), cell.y(), cell.width(), cell.height(), AeUi.ACCENT);
    }

    static void amount(GuiGraphics g, Font font, long value, Rect cell) {
        String text = formatAmount(value);
        var placement = amountPlacement(font.width(text), font.lineHeight);
        g.pose().pushPose();
        g.pose().translate(cell.x() + 1 + placement.x(), cell.y() + 1 + placement.y(), 200);
        g.pose().scale(placement.scale(), placement.scale(), 1);
        g.drawString(font, text, 0, 0, AeUi.HILITE, true);
        g.pose().popPose();
    }

    /** Offsets within the 16 px face; leave room for the font's shadow at its lower/right edge. */
    static AmountPlacement amountPlacement(int textWidth, int lineHeight) {
        float scale = Math.min(.5f, 13f / Math.max(1, textWidth));
        return new AmountPlacement(14 - textWidth * scale, 15 - lineHeight * scale, scale);
    }

    static String formatAmount(long amount) {
        String[] suffix = {"", "K", "M", "B", "T", "Q", "Qi"};
        double value = amount;
        int unit = 0;
        while (value >= 1000 && unit < suffix.length - 1) { value /= 1000; unit++; }
        if (unit == 0) return Long.toString(amount);
        String number = String.format(Locale.ROOT, "%.1f", value);
        if (number.endsWith(".0")) number = number.substring(0, number.length() - 2);
        return number + suffix[unit];
    }

    record AmountPlacement(float x, float y, float scale) { }
}
