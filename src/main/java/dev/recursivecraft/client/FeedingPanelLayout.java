package dev.recursivecraft.client;

/** Local feeding page fit only; never changes Minecraft's window GUI scale. */
public final class FeedingPanelLayout {
    public static final int MAX_WIDTH = 224, MAX_HEIGHT = FeedingRuleLayout.panelHeight(6);
    private FeedingPanelLayout() { }

    public static double scale(int viewportWidth, int viewportHeight, int nativeWidth, int toolbarWidth) {
        int availableWidth = Math.max(1, viewportWidth - nativeWidth - Math.max(64, toolbarWidth) - 8 + 2);
        return Math.min(1, Math.min(availableWidth / (double)MAX_WIDTH,
                Math.max(1, viewportHeight - 16) / (double)MAX_HEIGHT));
    }

    public static int reserve(double scale, int toolbarWidth) {
        return Math.max(0, (int)Math.floor(MAX_WIDTH * scale) - 2 - Math.max(64, toolbarWidth));
    }

    public static int top(int nativeTop, int viewportHeight, double scale) {
        return Math.max(8, Math.min(nativeTop, viewportHeight - (int)Math.ceil(MAX_HEIGHT * scale) - 8));
    }
}
