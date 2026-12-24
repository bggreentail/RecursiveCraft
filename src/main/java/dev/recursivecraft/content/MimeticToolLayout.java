package dev.recursivecraft.content;

/** Main-page geometry shared by the real menu slots and the client sections. */
public final class MimeticToolLayout {
    public static final int WIDTH = 370, UPGRADE_X = 202, UPGRADE_Y = 43, UPGRADE_PITCH = 21;
    public static final int UPGRADE_TOGGLE_X = 284, UPGRADE_SETTINGS_X = 260;
    public static final int TOOL_SLOT_X = 20, TOOL_SLOT_Y = 44;
    private MimeticToolLayout() { }
    public static int upgradeRows(int count) { return Math.max(6, count); }
    public static int controlsY(int capacity) { return (capacity >= 18 ? 86 : 68) + 24; }
    public static int priorityY(int capacity) { return controlsY(capacity) + 20; }
    public static int inventoryY(int upgradeCount, int capacity) {
        return Math.max(controlsY(capacity) + 44, 44 + upgradeRows(upgradeCount) * UPGRADE_PITCH) + 25;
    }
    public static int height(int upgradeCount, int capacity) { return inventoryY(upgradeCount, capacity) + 82; }
}
