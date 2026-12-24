package dev.recursivecraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Production painting shared with the offline binding preview. */
final class MachineMappingUi {
    private MachineMappingUi() {}
    static void frame(GuiGraphics g, Font font, MachineMappingLayout layout, int x, int y,
                      String title, String machine, String coordinates, String count, String mode) {
        AeUi.panel(g, x, y, layout.panelWidth(), layout.height());
        var rail = layout.helpRail();
        AeUi.sideTab(g, x + rail.x(), y + rail.y(), rail.width(), rail.height(), true);
        g.drawString(font, font.plainSubstrByWidth(title, layout.panelWidth() - 46 - font.width(mode)), x + 30, y + 12, AeUi.TEXT, false);
        g.drawString(font, mode, x + layout.panelWidth() - 8 - font.width(mode), y + 12, AeUi.MUTED, false);
        g.fill(x + 8, y + 30, x + layout.panelWidth() - 8, y + 31, AeUi.HILITE);
        g.drawString(font, font.plainSubstrByWidth(machine, layout.panelWidth() - 16), x + 8, y + 36, AeUi.TEXT, false);
        g.drawString(font, font.plainSubstrByWidth(coordinates, layout.panelWidth() - 24 - font.width(count)), x + 8, y + 49, AeUi.MUTED, false);
        g.drawString(font, count, x + layout.panelWidth() - 8 - font.width(count), y + 49, AeUi.MUTED, false);
        var list = layout.list();
        AeUi.wellFrame(g, x + list.x(), y + list.y(), list.width(), list.height());
    }
    static void row(GuiGraphics g, Font font, MachineMappingLayout layout, int x, int y, int index,
                    String name, String id, boolean selected, boolean hover) {
        var r = layout.row(index); int rx = x + r.x(), ry = y + r.y();
        if (selected || hover) g.fill(rx, ry, rx + r.width(), ry + r.height(), selected ? 0xFFA6C5CF : 0xFFD8DBE4);
        g.fill(rx + 5, ry + 8, rx + 13, ry + 16, AeUi.SHADOW);
        g.fill(rx + 6, ry + 9, rx + 12, ry + 15, selected ? AeUi.ACCENT : AeUi.SUNK);
        if (selected) g.fill(rx + 8, ry + 10, rx + 10, ry + 14, AeUi.HILITE);
        g.drawString(font, font.plainSubstrByWidth(name, r.width() - 26), rx + 22, ry + 3, AeUi.TEXT, false);
        g.drawString(font, font.plainSubstrByWidth(id, r.width() - 26), rx + 22, ry + 14, AeUi.MUTED, false);
    }
    static void scrollbar(GuiGraphics g, MachineMappingLayout layout, int x, int y, int count, int scroll) {
        var r = layout.scrollbar();
        AeUi.wellScrollbar(g, x + r.x(), y + r.y(), r.width(), r.height(), layout.visibleRows(), scroll, count);
    }
}
