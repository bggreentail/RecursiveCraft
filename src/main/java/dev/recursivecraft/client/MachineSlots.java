package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.resources.ResourceLocation;

/** AE2 19.2.17 ordinary and upgrade slots. All anchors are 16px item origins, never the frame origin. */
final class MachineSlots {
    private MachineSlots() {}

    static void player(GuiGraphics g, int x, int y, int barY) {
        grid(g, x, y, 9, 3);
        grid(g, x, barY, 9, 1);
    }

    static void grid(GuiGraphics g, int x, int y, int columns, int rows) {
        int right = x + 18 * columns - 1, bottom = y + 18 * rows - 1;
        g.fill(x - 1, y - 1, right, bottom, AeUi.HILITE);
        g.fill(x, y, right - 1, bottom - 1, AeUi.PANEL);
        for (int row = 0; row < rows; row++)
            for (int col = 0; col < columns; col++)
                face(g, x + col * 18, y + row * 18);
    }

    static void single(GuiGraphics g, int x, int y) { grid(g, x, y, 1, 1); }

    static void face(GuiGraphics g, int x, int y) {
        try (var scope = MachineLayoutCapture.slotFrame(g, x - 1, y - 1)) {
            g.fill(x, y, x + 16, y + 1, AeUi.FACE);
            g.fill(x, y + 1, x + 16, y + 16, AeUi.SUNK);
        }
    }

    private static final ResourceLocation UPGRADE_PANEL =
            ResourceLocation.fromNamespaceAndPath("ae2", "textures/guis/extra_panels.png");

    // AE2 UpgradesPanel: a joined right rail or its inner cells for embedded groups.
    // Use the installed resource pack, without letting the widget relocate the real Menu slots.
    static void upgrades(GuiGraphics g, int x, int y, int columns, int rows, boolean rail) {
        for (int row = 0; row < rows; row++) {
            int top = rail && row == 0 ? 5 : 0;
            int bottom = rail && row == rows - 1 ? 7 : 0;
            for (int col = 0; col < columns; col++) {
                int sx = x - 1 + col * 18, sy = y - 1 + row * 18;
                g.blit(UPGRADE_PANEL, sx, sy - top, 0, 5 - top,
                        rail ? 23 : 18, 18 + top + bottom, 128, 128);
            }
        }
        int left = x - 1, right = left + columns * 18, end = y - 1 + rows * 18;
        g.fill(left, y - 1, right, y, AeUi.HILITE);
        g.fill(left, end - 1, right, end, AeUi.HILITE);
        g.fill(left, y, left + 1, end - 1, AeUi.HILITE);
        g.fill(right - 1, y, right, end - 1, AeUi.HILITE);
    }

    static void upgradeMark(GuiGraphics g, Slot slot, int left, int top) {
        if (!slot.hasItem()) {
            try (var scope = MachineLayoutCapture.slotFrame(g,left+slot.x-1,top+slot.y-1)) {
                AeUi.icon(g, left + slot.x, top + slot.y, 240, 208);
            }
        }
    }

    // The container owns the hovered slot, click/quick-craft state and stack decorations.
    static void highlight(GuiGraphics g, Slot slot) {
        if (slot.isActive() && slot.isHighlightable()) hover(g, slot.x, slot.y);
    }

    static void hover(GuiGraphics g, int x, int y) {
        int edge = 0xFFDAFFFF, tint = 0x669CD3FF;
        g.hLine(x, x + 16, y - 1, edge);
        g.hLine(x - 1, x + 16, y + 16, edge);
        g.vLine(x - 1, y - 2, y + 16, edge);
        g.vLine(x + 16, y - 2, y + 16, edge);
        g.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 16, tint, tint, 0);
    }
}
