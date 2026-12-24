package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/** Keeps ToolUpgradeClient's tool groups, identity-based transfers and draggable priority order. */
public final class ToolUpgradePanel extends TerminalSidecarPanel {
    public static final int HEIGHT=250;
    private ToolUpgradePanel(AbstractContainerScreen<?> screen) { super(screen,"tools",HEIGHT); }
    static void attach(Screen screen) {
        if(screen instanceof AbstractContainerScreen<?> container && screen instanceof NativeSmeltingTerminal)
            new ToolUpgradePanel(container).show();
    }
    static ToolUpgradePanel current() { return active instanceof ToolUpgradePanel panel?panel:null; }
    @Override void draw(GuiGraphics g,int mx,int my,float partial) { ToolUpgradeClient.draw(g,mx,my); }
    @Override void click(double x,double y,int button) { ToolUpgradeClient.beginGesture(); ToolUpgradeClient.click(screen,x,y,button); }
    @Override boolean outsideClick(double x,double y,int button) {
        ToolUpgradeClient.beginGesture();
        return button==0&&Screen.hasShiftDown()&&ToolUpgradeClient.inventoryMove(screen,x,y);
    }
    @Override boolean drag(double x,double y,int button) {
        var l=shell.layout();
        return ToolUpgradeClient.drag(screen,x,y,l.x()+(x+1)*l.scale(),l.y()+(y+1)*l.scale(),button);
    }
    @Override boolean release(double x,double y,int button) { return ToolUpgradeClient.release(screen,x,y,button); }
    @Override boolean key(int key,int scan,int mods) { return ToolUpgradeClient.key(key); }
    @Override void closed() { ToolUpgradeClient.closePanel(); }
}
