package dev.recursivecraft.client;

/** Shared drawing, hit testing and drag geometry for two-line buff rule rows. */
public final class FeedingRuleLayout {
    public static final int TOP = 62, HEIGHT = 34, STRIDE = 38;
    public static final int TITLE_X = 52, TITLE_Y = 6, EFFECT_Y = 18, EFFECT_HEIGHT = 16;
    public static final int SUMMARY_Y = EFFECT_Y + 4, TOGGLE_HEIGHT = 18;
    private FeedingRuleLayout() { }
    public static int y(int visibleIndex) { return TOP + visibleIndex * STRIDE; }
    public static int panelHeight(int visibleRows) { return TOP + visibleRows * STRIDE + 6; }
    public static int toggleX(int panelWidth) { return panelWidth - 8 - 23 - 11; }
    public static int titleWidth(int panelWidth) { return toggleX(panelWidth) + 11 - 8 - TITLE_X; }
    public static int effectWidth(int panelWidth) { return panelWidth - 8 - TITLE_X; }
    public static int index(double localY) {
        if (localY < TOP) return -1;
        int row = (int)((localY - TOP) / STRIDE);
        return localY - y(row) < HEIGHT ? row : -1;
    }
}
