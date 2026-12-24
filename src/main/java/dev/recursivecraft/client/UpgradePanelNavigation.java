package dev.recursivecraft.client;

import java.util.Set;

/** One terminal owner across all reply channels; independent of Minecraft for offline checks. */
public final class UpgradePanelNavigation {
    public static final Set<String> COMPACT = Set.of("acceleration", "magnet", "lighting", "experience",
            "fluid", "feeding", "smelting", "tools", "projection", "mining", "power", "growth", "detector", "replenishment");
    public static final Set<String> TYPED_REPLY = Set.of("tools", "acceleration", "power", "growth", "detector", "replenishment");
    private Object screen;
    private String page = "";
    private boolean waiting, switching;
    public void request(Object screen, String page, Runnable closePanels) {
        this.screen = screen; this.page = page; waiting = true;
        transition(closePanels);
    }
    public void activate(Object screen, String page, Runnable closePanels) {
        this.screen = screen; this.page = page; waiting = false;
        transition(closePanels);
    }
    private void transition(Runnable closePanels) {
        boolean previous = switching; switching = true;
        try { closePanels.run(); } finally { switching = previous; }
    }
    public boolean matches(Object screen, String page) { return this.screen == screen && this.page.equals(page); }
    public boolean awaiting(Object screen, String page) { return waiting && !switching && matches(screen, page); }
    public boolean accept(Object screen, String page) {
        if (!awaiting(screen, page)) return false;
        waiting = false; return true;
    }
    public boolean acceptState(Object screen, String page) { return !TYPED_REPLY.contains(page) && accept(screen,page); }
    public static boolean suppressLegacy(String page, boolean panelOpen) { return panelOpen || COMPACT.contains(page); }
    public boolean mayResume(Object screen, String page) {
        return !switching && !waiting && (this.screen == null || matches(screen, page));
    }
    public void cancel(Object screen) {
        if (this.screen != screen) return;
        this.screen = null; page = ""; waiting = false;
    }
    public void clear() { screen=null; page=""; waiting=false; switching=false; }
}
