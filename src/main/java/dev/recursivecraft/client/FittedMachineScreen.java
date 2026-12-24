package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/** Fits the entire silhouette locally without changing the player's global GUI scale. */
abstract class FittedMachineScreen<M extends AbstractContainerMenu> extends AbstractContainerScreen<M>
        implements ContainerScreenGeometry {
    private MachineViewport viewport;
    private boolean contentCoordinates;
    private final MachineScrollDrag drag = new MachineScrollDrag();

    protected final boolean grabTrack(double mx, double my, int x, int y, int height,
                                      int visible, int total, int offset, java.util.function.IntConsumer set) {
        return drag.press(mx, my, x, y, height, visible, total, offset, set);
    }
    protected final int logicalWidth() { return (int)Math.ceil(width / contentScale()); }
    protected final int logicalHeight() { return (int)Math.ceil(height / contentScale()); }
    final net.minecraft.client.renderer.Rect2i screenArea(int x, int y, int w, int h) {
        double scale = contentScale();
        int left = (int)Math.floor(x * scale), top = (int)Math.floor(y * scale);
        return new net.minecraft.client.renderer.Rect2i(left, top,
                (int)Math.ceil((x + w) * scale) - left, (int)Math.ceil((y + h) * scale) - top);
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        renderBg(g, partial, mx, my);
    }
    @Override protected boolean hasClickedOutside(double x, double y, int left, int top, int button) {
        return x < left - leftRail() || y < top || x >= left + imageWidth + rightRail() || y >= top + imageHeight;
    }
    FittedMachineScreen(M menu, Inventory inventory, Component title) { super(menu, inventory, title); }
    protected int leftRail() { return 0; }
    protected int rightRail() { return 0; }
    @Override protected void init() {
        super.init();
        drag.cancel();
        refit();
    }
    protected final void refit() {
        viewport = MachineViewport.fit(width, height, imageWidth, imageHeight, leftRail(), rightRail());
        leftPos = viewport.left(); topPos = viewport.top();
    }
    protected boolean ordinarySlot(Slot slot) { return true; }
    @Override protected void renderSlotHighlight(GuiGraphics g, Slot slot, int mx, int my, float partial) {
        if (ordinarySlot(slot)) MachineSlots.highlight(g, slot);
        else super.renderSlotHighlight(g, slot, mx, my, partial);
    }
    protected final double local(double coordinate) { return viewport == null ? coordinate : viewport.local(coordinate); }
    private <T> T inContent(java.util.function.Supplier<T> action) {
        boolean previous = contentCoordinates;
        contentCoordinates = true;
        try { return action.get(); } finally { contentCoordinates = previous; }
    }
    @Override public final void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, width, height, 0xA8000000);
        g.pose().pushPose();
        if (!MachineLayoutEditor.editing(this)) g.pose().scale((float)contentScale(), (float)contentScale(), 1);
        try { inContent(() -> { renderContent(g, (int)local(mx), (int)local(my), partial); return null; }); }
        finally { g.flush(); g.pose().popPose(); }
        renderOverlay(g, mx, my, partial);
    }
    /** Screen-space overlay, for text which must remain readable at the native GUI scale. */
    protected void renderOverlay(GuiGraphics g, int mx, int my, float partial) {}
    protected void renderContent(GuiGraphics g, int mx, int my, float partial) { super.render(g, mx, my, partial); }
    @Override public final boolean mouseClicked(double x, double y, int button) { return inContent(() -> clickContent(local(x), local(y), button)); }
    protected boolean clickContent(double x, double y, int button) { return super.mouseClicked(x, y, button); }
    @Override public final boolean mouseScrolled(double x, double y, double dx, double dy) { return inContent(() -> scrollContent(local(x), local(y), dx, dy)); }
    protected boolean scrollContent(double x, double y, double dx, double dy) { return super.mouseScrolled(x, y, dx, dy); }
    @Override public final boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && drag.move(local(y))) return true;
        return inContent(() -> dragContent(local(x), local(y), button, local(dx), local(dy)));
    }
    protected boolean dragContent(double x, double y, int button, double dx, double dy) {
        return super.mouseDragged(x, y, button, dx, dy);
    }
    @Override public final boolean mouseReleased(double x, double y, int button) {
        if (button == 0 && drag.cancel()) return true;
        return inContent(() -> releaseContent(local(x), local(y), button));
    }
    protected boolean releaseContent(double x, double y, int button) { return super.mouseReleased(x, y, button); }
    @Override public void mouseMoved(double x, double y) { inContent(() -> { super.mouseMoved(local(x), local(y)); return null; }); }
    @Override protected boolean isHovering(int x, int y, int width, int height, double mx, double my) {
        // Mouse Tweaks invokes native findSlot directly using physical GUI coordinates.
        // Native render/click/drag paths have already been mapped exactly once above.
        return super.isHovering(x, y, width, height,
                contentCoordinates ? mx : local(mx), contentCoordinates ? my : local(my));
    }
    @Override public double contentScale() { return viewport == null ? 1 : viewport.scale(); }
    @Override public InferencePanelLayout.Rect panelBounds() {
        return new InferencePanelLayout.Rect((int)Math.floor((leftPos-leftRail())*contentScale()),
                (int)Math.floor(topPos*contentScale()), (int)Math.ceil((imageWidth+leftRail()+rightRail())*contentScale()),
                (int)Math.ceil(imageHeight*contentScale()));
    }
    @Override public InferencePanelLayout.Rect slotBounds(Slot slot) {
        return new InferencePanelLayout.Rect((int)Math.floor((leftPos+slot.x)*contentScale()),
                (int)Math.floor((topPos+slot.y)*contentScale()), (int)Math.ceil(16*contentScale()), (int)Math.ceil(16*contentScale()));
    }
    @Override public int getGuiLeft() { return (int)Math.floor(leftPos*contentScale()); }
    @Override public int getGuiTop() { return (int)Math.floor(topPos*contentScale()); }
    @Override public int getXSize() { return (int)Math.ceil(imageWidth*contentScale()); }
    @Override public int getYSize() { return (int)Math.ceil(imageHeight*contentScale()); }
}
