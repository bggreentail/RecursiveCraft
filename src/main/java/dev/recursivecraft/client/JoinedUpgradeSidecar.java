package dev.recursivecraft.client;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.ICompositeWidget;
import appeng.client.gui.widgets.IconButton;
import appeng.client.gui.widgets.UpgradesPanel;
import appeng.menu.SlotSemantics;
import dev.recursivecraft.mixin.AeBaseScreenAccessor;
import dev.recursivecraft.mixin.WidgetContainerAccessor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;

/** Shared shell copied from the time upgrade: only the native upgrade slots are hidden. */
public final class JoinedUpgradeSidecar {
    public static final int WIDTH = 176, PAD = 8, RETURN_W = 18, RETURN_H = 20;
    public static final int RETURN_X = WIDTH - RETURN_W - 1, RETURN_Y = -6;
    private static JoinedUpgradeSidecar active;
    final AbstractContainerScreen<?> screen;
    final int width, height, leftOverhang;
    int rightTabWidth;
    /** Optional header actions immediately to the left of the protruding native return tab. */
    int headerActionsWidth;
    boolean feedingWindowFit;
    boolean replenishment, folded;
    private final Map<String, ICompositeWidget> hiddenPanels = new HashMap<>();
    private boolean hidden, originallyHidden;
    private AccelerationPanelLayout geometry;

    JoinedUpgradeSidecar(AbstractContainerScreen<?> screen, int height) { this(screen, WIDTH, height); }
    JoinedUpgradeSidecar(AbstractContainerScreen<?> screen, int width, int height) {
        this.width = width;
        this.screen = screen;
        this.height = height;
        int toolbarLeft = screen.getGuiLeft();
        for (var child : screen.children()) if (child instanceof IconButton button && button.visible)
            toolbarLeft = Math.min(toolbarLeft, button.getX() - 4);
        leftOverhang = screen.getGuiLeft() - toolbarLeft;
    }

    void show() {
        if (active != null && active != this) active.close();
        active = this; hideSlots();
    }
    void close() {
        if (hidden && screen instanceof AEBaseScreen<?> ae) {
            composites().putAll(hiddenPanels);
            hiddenPanels.clear();
            ae.setSlotsHidden(SlotSemantics.UPGRADE, originallyHidden);
            hidden = false;
        }
        if (active == this) active = null;
    }
    private Map<String, ICompositeWidget> composites() {
        return ((WidgetContainerAccessor) ((AeBaseScreenAccessor) screen).recursivecraft$getWidgets())
                .recursivecraft$getCompositeWidgets();
    }
    private void hideSlots() {
        if (!(screen instanceof AEBaseScreen<?> ae)) return;
        if (!hidden) {
            originallyHidden = ((AeBaseScreenAccessor) screen).recursivecraft$getHiddenSlots().contains(SlotSemantics.UPGRADE);
            hidden = true;
        }
        composites().entrySet().removeIf(entry -> {
            if (!(entry.getValue() instanceof UpgradesPanel)) return false;
            hiddenPanels.putIfAbsent(entry.getKey(), entry.getValue());
            return true;
        });
        ae.setSlotsHidden(SlotSemantics.UPGRADE, true);
    }
    public static boolean isOpenOn(Screen screen) { return active != null && active.screen == screen; }
    public static void afterInit(Screen screen) { if (isOpenOn(screen)) active.hideSlots(); }
    boolean overlay() {
        return replenishment && ReplenishmentLayout.needsOverlay(screen.width, screen.getXSize(), screen.getYSize(), leftOverhang);
    }
    boolean compactRail() { return folded && overlay(); }
    int contentWidth() { return compactRail() ? ReplenishmentLayout.RAIL_WIDTH : width; }

    public static int reserveWidth(AbstractContainerScreen<?> screen) {
        if (isOpenOn(screen) && active.feedingWindowFit)
            return FeedingPanelLayout.reserve(active.feedingScale(), active.leftOverhang);
        // Reserve only the marker rail. Folding the editor never moves real inventory slots.
        if (isOpenOn(screen) && active.overlay()) {
            int rail = ReplenishmentLayout.overlay(screen.width, screen.height, true).width();
            return Math.max(0, rail + 6 - active.leftOverhang);
        }
        if (isOpenOn(screen) && active.replenishment) active.folded = false;
        return isOpenOn(screen) ? AccelerationPanelLayout.reserve(screen.width, screen.getXSize(),
                screen.getYSize(), active.leftOverhang, active.width + active.rightTabWidth, active.height) - active.leftOverhang : 0;
    }
    public static Rect2i panelArea(Screen screen) {
        if (!isOpenOn(screen)) return null;
        var g = active.layout();
        int top = g.y() + (int) Math.floor((1 + RETURN_Y) * g.scale());
        if (active.overlay()) return new Rect2i(g.x(), top, g.width(), g.y() + g.height() - top);
        return new Rect2i(g.x() - 19, top, g.width() + 19 + (int)Math.ceil(active.rightTabWidth * g.scale()), g.y() + g.height() - top);
    }
    AccelerationPanelLayout layout() {
        if (overlay()) return ReplenishmentLayout.overlay(screen.width, screen.height, folded);
        if (feedingWindowFit) {
            double scale = feedingScale();
            return geometry = new AccelerationPanelLayout(screen.getGuiLeft() + screen.getXSize() - 2,
                    FeedingPanelLayout.top(screen.getGuiTop(), screen.height, scale),
                    (int)Math.floor(width * scale), (int)Math.floor(height * scale), scale);
        }
        geometry = AccelerationPanelLayout.of(screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize(),
                screen.getYSize(), screen.width, width + rightTabWidth, height);
        if (rightTabWidth > 0) geometry = new AccelerationPanelLayout(geometry.x(), geometry.y(),
                (int)Math.floor(width * geometry.scale()), geometry.height(), geometry.scale());
        return geometry;
    }
    private double feedingScale() {
        return FeedingPanelLayout.scale(net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth(),
                screen.height, screen.getXSize(), leftOverhang);
    }
    double mouseX(double x) { var g = layout(); return g.x() + (x - g.x()) / g.scale(); }
    double mouseY(double y) { var g = layout(); return g.y() + (y - g.y()) / g.scale(); }
    boolean inside(double x, double y) {
        var g = layout();
        if (rightTabWidth > 0 && x >= g.x() + width && x < g.x() + width + rightTabWidth
                && y >= g.y() + 39 && y < g.y() + 69) return true;
        if (headerContains(contentWidth(),compactRail() ? 0 : headerActionsWidth,x-g.x()-1,y-g.y()-1)) return true;
        if (overlay()) return x >= g.x() && x < g.x() + contentWidth() && y >= g.y() && y < g.y() + height;
        int shoulder = screen instanceof NativeSmeltingTerminal terminal ? terminal.recursivecraft$upgradePanelTop() + 5 : g.y() + g.height();
        double screenY = g.y() + (y - g.y()) * g.scale();
        double join = screenY >= shoulder ? g.x() - 19 / g.scale() : g.x();
        return x >= join && x < g.x() + width && y >= g.y() && y < g.y() + height;
    }
    static boolean headerContains(int width,int actionsWidth,double x,double y) {
        int returnX=width-RETURN_W-1;
        return x>=returnX-actionsWidth && x<returnX+RETURN_W && y>=RETURN_Y && y<RETURN_Y+RETURN_H;
    }
    Rect2i rect(int x, int y, int width, int height) {
        var g = layout();
        return new Rect2i(g.x() + (int) Math.floor((1 + x) * g.scale()),
                g.y() + (int) Math.floor((1 + y) * g.scale()),
                Math.max(1, (int) Math.ceil(width * g.scale())), Math.max(1, (int) Math.ceil(height * g.scale())));
    }
    void begin(GuiGraphics graphics) {
        var g = layout();
        int left = g.x(), top = g.y(), right = left + g.width(), bottom = top + g.height();
        graphics.pose().pushPose();
        if (overlay()) {
            graphics.pose().translate(0, 0, 160);
            AeUi.panel(graphics, left, top, g.width(), g.height());
        } else {
            int shoulder = screen instanceof NativeSmeltingTerminal terminal ? terminal.recursivecraft$upgradePanelTop() + 5 : bottom;
            int lowerJoin = left - 19;
            graphics.fill(left, top, right, bottom, AeUi.PANEL);
            if (shoulder < bottom) graphics.fill(lowerJoin, shoulder, left, bottom, AeUi.PANEL);
            graphics.fill(left, top, right, top + 1, AeUi.EDGE);
            graphics.fill(left, top + 1, right - 1, top + 2, AeUi.HILITE);
            graphics.fill(right - 1, top, right, bottom, AeUi.EDGE);
            graphics.fill(right - 2, top + 1, right - 1, bottom - 4, AeUi.HILITE);
            int join = shoulder < bottom ? lowerJoin : left;
            graphics.fill(join, bottom - 4, right - 1, bottom - 3, AeUi.HILITE);
            boolean continuesBelow = bottom < screen.getGuiTop() + screen.getYSize();
            if (feedingWindowFit) {
                // The fixed-height family may extend above/below the native terminal.
                int nativeTop = screen.getGuiTop(), nativeBottom = nativeTop + screen.getYSize();
                if (top < nativeTop) {
                    nativeTop = Math.min(nativeTop, bottom);
                    graphics.fill(left, top, left + 1, nativeTop, AeUi.EDGE);
                    graphics.fill(left + 1, top + 1, left + 2, nativeTop, AeUi.HILITE);
                }
                if (bottom > nativeBottom) {
                    graphics.fill(join, nativeBottom, join + 1, bottom, AeUi.EDGE);
                    if (bottom > nativeBottom + 4) graphics.fill(join + 1, nativeBottom, join + 2, bottom - 4, AeUi.HILITE);
                }
            }
            int bandStart = continuesBelow ? join + 1 : join;
            graphics.fill(bandStart, bottom - 3, right - 1, bottom - 1, AeUi.SG_EDGE);
            graphics.fill(bandStart, bottom - 1, right, bottom, AeUi.EDGE);
            if (continuesBelow) graphics.fill(join, bottom - 3, join + 1, bottom, AeUi.HILITE);
        }
        graphics.pose().translate(left, top, 0);
        graphics.pose().scale((float) g.scale(), (float) g.scale(), 1);
        graphics.pose().translate(-left, -top, 0);
    }
    void end(GuiGraphics graphics) { graphics.pose().popPose(); }

    /** Center the visible text on the 16px title icon, shared by all upgrade pages. */
    static int headerTextY(int iconY) {
        return iconY + (16 - net.minecraft.client.Minecraft.getInstance().font.lineHeight + 1) / 2;
    }

    static void drawText(GuiGraphics g, String text, int x, int y, int color) {
        try (var layoutScope = MachineLayoutCapture.part(g,"text",text,x,y,net.minecraft.client.Minecraft.getInstance().font.width(text),9)) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        boolean mixed = text.codePoints().anyMatch(c -> c < 128) && text.codePoints().anyMatch(c -> c >= 0x2E80);
        for (int start = 0; start < text.length();) {
            boolean ascii = text.charAt(start) < 128;
            int end = start + 1;
            while (end < text.length() && (text.charAt(end) < 128) == ascii) end++;
            String part = text.substring(start, end);
            g.drawString(font, part, x, y + (mixed && ascii ? 1 : 0), color, false);
            x += font.width(part);
            start = end;
        }
    
        }
    }

    /** Text buttons share six pixels of horizontal padding; alternate labels keep a stable width. */
    public static int buttonWidth(String... keys) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        int width = 0;
        for (String key : keys) width = Math.max(width, font.width(net.minecraft.network.chat.Component.translatable(key)));
        return Math.max(24, width + 12);
    }

    /** Header actions share the current compact button face and native AE2 glyphs. */
    static void returnButton(GuiGraphics g, int x, int y, boolean hover) {
        headerButton(g, x, y, hover, appeng.client.gui.Icon.BACK);
    }
    static int helpX(int width) { return width - RETURN_W - 1 - 6 - RETURN_W; }
    static void helpButton(GuiGraphics g, int x, int y, boolean hover) {
        headerButton(g, x, y, hover, appeng.client.gui.Icon.HELP);
    }
    private static void headerButton(GuiGraphics g, int x, int y, boolean hover, appeng.client.gui.Icon icon) {
        int shift = hover ? 1 : 0;
        AeUi.button(g, x, y, RETURN_W, RETURN_H, hover);
        icon.getBlitter().dest(x + 1, y + 1 + shift).zOffset(3).blit(g);
    }

    /** Hit-area origin for a switch whose visible face is eight pixels after its label. */
    public static int toggleBesideLabelX(String label, int labelX) {
        return labelX + net.minecraft.client.Minecraft.getInstance().font.width(net.minecraft.network.chat.Component.translatable(label)) + 8 - 11;
    }
    /** The native switch is 23x12 inside a 34x24 hit area; align its face with the label. */
    static void toggleRow(GuiGraphics g, int x, int y, boolean on, boolean hover) {
        AeUi.toggle(g, x + 11, y + 4, on, hover);
    }
}
