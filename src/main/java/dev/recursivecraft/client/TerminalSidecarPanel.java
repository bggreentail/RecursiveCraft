package dev.recursivecraft.client;

import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Lifecycle and input routing for the remaining compact terminal upgrades. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public abstract class TerminalSidecarPanel {
    static TerminalSidecarPanel active;
    final AbstractContainerScreen<?> screen;
    final JoinedUpgradeSidecar shell;
    final String page;
    private boolean captured;

    TerminalSidecarPanel(AbstractContainerScreen<?> screen, String page, int height) { this(screen,page,176,height); }
    TerminalSidecarPanel(AbstractContainerScreen<?> screen, String page, int width, int height) {
        this.screen = screen;
        this.page = page;
        shell = new JoinedUpgradeSidecar(screen, width, height);
    }

    final void show() {
        NetworkLinkerUpgradeClient.preparePanel(screen, page);
        closeOn(screen);
        active = this;
        shell.show();
        if (!page.equals("growth")) ((NativeSmeltingTerminal) screen).recursivecraft$openUpgrade(page);
    }

    public static boolean isOpenOn(Screen screen) { return active != null && active.screen == screen; }
    public static void closeOn(Screen screen) {
        if (!isOpenOn(screen)) return;
        var previous = active;
        active = null;
        previous.closed();
        previous.shell.close();
        var terminal = (NativeSmeltingTerminal) screen;
        if (terminal.recursivecraft$upgradePage().equals(previous.page)) terminal.recursivecraft$openUpgrade("");
        if (previous.page.equals("growth") && screen instanceof AbstractContainerScreen<?> container)
            screen.resize(Minecraft.getInstance(), container.width, container.height);
    }

    final double localX(double x) { var l = shell.layout(); return shell.mouseX(x) - l.x() - 1; }
    final double localY(double y) { var l = shell.layout(); return shell.mouseY(y) - l.y() - 1; }
    static boolean hit(double x, double y, int left, int top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }
    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen)) return false;
        var panel = active;
        double mx = panel.localX(x), my = panel.localY(y);
        if (!panel.shell.inside(panel.shell.mouseX(x), panel.shell.mouseY(y))) {
            panel.blur();
            return panel.outsideClick(x, y, button);
        }
        panel.captured = true;
        if (hit(mx, my, panel.shell.contentWidth() - 19, JoinedUpgradeSidecar.RETURN_Y, 18, 20)) {
            if (button == 0) { UpgradeClickSound.play(); closeOn(screen); }
        } else panel.click(mx, my, button);
        return true;
    }
    public static boolean handleKey(Screen screen, int key, int scan, int modifiers) {
        if (!isOpenOn(screen)) return false;
        if (active.key(key, scan, modifiers)) return true;
        if (key == 256) { closeOn(screen); return true; }
        return false;
    }
    public static boolean handleChar(Screen screen, char ch, int modifiers) {
        return isOpenOn(screen) && active.character(ch, modifiers);
    }
    public static boolean handleScroll(Screen screen, double x, double y, double delta) {
        if (!isOpenOn(screen) || !active.shell.inside(active.shell.mouseX(x), active.shell.mouseY(y))) return false;
        active.scroll(active.localX(x), active.localY(y), delta);
        return true;
    }
    public static boolean handleDrag(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen)) return false;
        boolean handled=active.drag(active.localX(x), active.localY(y), button);
        if(handled)active.captured=true;
        return handled || active.captured;
    }
    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen)) return false;
        boolean consumed = active.release(active.localX(x), active.localY(y), button) || active.captured;
        active.captured = false;
        return consumed;
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Post event) {
        if (!isOpenOn(event.getScreen())) return;
        var panel = active;
        var g = event.getGuiGraphics();
        int mx = (int) panel.localX(event.getMouseX()), my = (int) panel.localY(event.getMouseY());
        var l = panel.shell.layout();
        panel.shell.begin(g);
        g.pose().translate(l.x() + 1, l.y() + 1, 100);
        if (!panel.shell.compactRail()) {
            if (!TerminalToolbarArt.drawUpgrade(g,panel.page,8,10)) g.renderItem(panel.icon(), 8, 10);
            text(g, panel.title(), 30, JoinedUpgradeSidecar.headerTextY(10));
        }
        JoinedUpgradeSidecar.returnButton(g, panel.shell.contentWidth() - 19, -6, hit(mx, my, panel.shell.contentWidth() - 19, -6, 18, 20));
        g.fill(8, 33, panel.shell.contentWidth()-8, 34, AeUi.HILITE);
        panel.draw(g, mx, my, event.getPartialTick());
        panel.shell.end(g);
        if (!panel.screen.getMenu().getCarried().isEmpty() && panel.shell.inside(panel.shell.mouseX(event.getMouseX()), panel.shell.mouseY(event.getMouseY()))) {
            g.pose().pushPose(); g.pose().translate(0, 0, 400);
            g.renderItem(panel.screen.getMenu().getCarried(), event.getMouseX()-8, event.getMouseY()-8);
            g.renderItemDecorations(Minecraft.getInstance().font, panel.screen.getMenu().getCarried(), event.getMouseX()-8, event.getMouseY()-8);
            g.pose().popPose();
        }
    }
    @SubscribeEvent public static void closing(ScreenEvent.Closing event) {
        if (!isOpenOn(event.getScreen())) return;
        active.closed(); active.shell.close(); active = null;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        CraftingCpuSidecar.tickCurrent();
        PowerUpgradePanel.tickCurrent();
        ReplenishmentUpgradePanel.tickCurrent();
    }
    static void text(GuiGraphics g, String text, int x, int y) { JoinedUpgradeSidecar.drawText(g, text, x, y, AeUi.TEXT); }
    ItemStack icon() { return AeTerminalButtons.upgradeIcon(NetworkLinkerUpgradeData.Upgrade.parse(page)); }
    String title() { return Component.translatable("gui.recursivecraft.linker_upgrade." + page).getString(); }
    static void toggle(GuiGraphics g, String label, int y, boolean value, int mx, int my) {
        toggle(g,label,y,value,mx,my,24);
    }
    static void toggle(GuiGraphics g, String label, int y, boolean value, int mx, int my, int rowHeight) {
        text(g, label, 8, y+6);
        JoinedUpgradeSidecar.toggleRow(g, 134, y, value, hit(mx, my, 134, y, 34, rowHeight));
    }
    abstract void draw(GuiGraphics g, int mx, int my, float partialTick);
    abstract void click(double x, double y, int button);
    void closed() {}
    void blur() {}
    boolean outsideClick(double x, double y, int button) { return false; }
    boolean key(int key, int scan, int modifiers) { return false; }
    boolean character(char ch, int modifiers) { return false; }
    void scroll(double x, double y, double delta) {}
    boolean drag(double x, double y, int button) { return false; }
    boolean release(double x, double y, int button) { return false; }
}
