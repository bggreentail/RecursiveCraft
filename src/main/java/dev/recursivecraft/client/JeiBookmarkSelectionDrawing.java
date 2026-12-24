package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;

/** Plain bookmark group; intentionally independent of the terminal's AE controls. */
public final class JeiBookmarkSelectionDrawing {
    public static void background(GuiGraphics graphics,JeiBookmarkSelectionLayout.Area area,boolean hovered){
        background(graphics,area);
        if(hovered){graphics.fill(area.x()+1,area.y()+1,area.right()-1,area.bottom()-1,0x55FFFFFF);graphics.renderOutline(area.x(),area.y(),area.width(),area.height(),0xFFFFFFFF);}
    }
    public static void resizeGrip(GuiGraphics graphics,JeiBookmarkSelectionLayout.Area area){
        graphics.fill(area.right()-5,area.bottom()-2,area.right()-1,area.bottom()-1,0xFFFFFFFF);
        graphics.fill(area.right()-2,area.bottom()-5,area.right()-1,area.bottom()-1,0xFFFFFFFF);
    }
    private JeiBookmarkSelectionDrawing() { }
    public static void background(GuiGraphics graphics, JeiBookmarkSelectionLayout.Box box) {
        background(graphics,box.area());
    }
    public static void background(GuiGraphics graphics, JeiBookmarkSelectionLayout.Area area) {
        graphics.fill(area.x(), area.y(), area.right(), area.bottom(), 0xB0181818);
        graphics.renderOutline(area.x(), area.y(), area.width(), area.height(), 0xFF888888);
    }
    public static void scrollbar(GuiGraphics graphics, JeiBookmarkSelectionLayout.Box box, int count, int scroll) {
        int maxScroll = box.maxScroll(count);
        if (maxScroll == 0) return;
        var area = box.area();
        int height = Math.max(3, (area.height() - 4) / (maxScroll + 1));
        int y = area.y() + 2 + (area.height() - 4 - height) * Math.clamp(scroll, 0, maxScroll) / maxScroll;
        graphics.fill(area.right() - 2, y, area.right() - 1, y + height, 0xFFBBBBBB);
    }
}
