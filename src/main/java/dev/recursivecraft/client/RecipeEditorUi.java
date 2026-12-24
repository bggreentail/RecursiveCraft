package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Formal panel/slot renderer also executed by the offline preview. */
final class RecipeEditorUi {
    private RecipeEditorUi() { }
    static void draw(GuiGraphics g, RecipeEditorLayout layout, boolean visual, int selected, int scroll, int total) {
        int x = layout.x(), y = layout.y(), w = layout.width(), h = layout.height();
        AeUi.panel(g, x, y, w, h);
        AeUi.sideTab(g, x - 28, y, 30, 34, true);
        g.fill(x + 8, y + 36, x + w - 8, y + 37, AeUi.HILITE);
        g.fill(x + layout.listWidth() + 12, y + 42, x + layout.listWidth() + 13, y + h - 34, AeUi.DIM);
        if (visual) {
            var arrow = layout.arrow();
            int centerY = layout.recipeCenterY();
            g.fill(arrow.x(), centerY - 1, arrow.x() + 10, centerY + 1, AeUi.MUTED);
            for (int column = 0; column < 5; column++)
                g.fill(arrow.x() + 9 + column, centerY - 5 + column,
                        arrow.x() + 10 + column, centerY + 5 - column, AeUi.MUTED);
            for (int i = 0; i < 10; i++) {
                var r = i == 9 ? layout.output() : layout.input(i);
                AeUi.slotFrame(g, r.x(), r.y(), AeUi.PANEL);
                if (i == selected) g.renderOutline(r.x(), r.y(), r.width(), r.height(), AeUi.ACCENT);
            }
        }
        if (total > layout.rows()) AeUi.wellScrollbar(g, x + layout.listWidth() + 7, y + 44, 4, layout.rows() * 18,
                layout.rows() * 18, scroll * 18, total * 18);
    }
}
