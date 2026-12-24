package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Native numeric editing with compact AE text, inside a separately drawn field frame. */
final class RegionValueBox extends CompactUpgradeEditBox {
    RegionValueBox(int width,int height) { super(width,height,Component.empty()); }
    @Override public void renderWidget(GuiGraphics g,int mx,int my,float partial) {
        g.pose().pushPose();
        g.pose().translate(3,(getHeight()-8)/2,0);
        super.renderWidget(g,mx,my,partial);
        g.pose().popPose();
    }
}
