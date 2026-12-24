package dev.recursivecraft.client;

import dev.recursivecraft.content.ProjectionMaterialTooltip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;

/** JEI/vanilla tooltip renderer for live material checklists. */
public final class ProjectionMaterialClientTooltip implements ClientTooltipComponent {
    private final ProjectionMaterialTooltip tooltip;

    public ProjectionMaterialClientTooltip(ProjectionMaterialTooltip tooltip) {
        this.tooltip = tooltip;
    }

    @Override
    public int getHeight() {
        return Math.max(0, tooltip.rows().size() * 20 + 2);
    }

    @Override
    public int getWidth(Font font) {
        int width = 0;
        for (ProjectionMaterialTooltip.Row row : tooltip.rows()) {
            width = Math.max(width, 20 + font.width(text(row)));
        }
        return width;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
        int rowY = y;
        for (ProjectionMaterialTooltip.Row row : tooltip.rows()) {
            graphics.renderItem(row.stack(), x, rowY);
            graphics.renderItemDecorations(font, row.stack(), x, rowY);
            graphics.drawString(font, text(row), x + 20, rowY + 4, 0xFFFF7280, false);
            rowY += 20;
        }
    }

    private static String text(ProjectionMaterialTooltip.Row row) {
        return row.name() + "  " + row.detail();
    }
}
