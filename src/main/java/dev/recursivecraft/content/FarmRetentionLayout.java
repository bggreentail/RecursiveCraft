package dev.recursivecraft.content;

/** Shared GUI coordinates, independent of texture resolution and window GUI scale. */
public final class FarmRetentionLayout {
    private FarmRetentionLayout() { }
    public static final int WIDTH=180, HEIGHT=246, INVENTORY_Y=164, HOTBAR_Y=222;
    public static int x(int index) { return 11+(index%8)*20; }
    public static int keyY(int index) { return 28+(index/8)*38; }
    public static int reserveY(int index) { return keyY(index)+18; }
    public static final int MINIMUM_Y=108, READOUT_Y=132;
}
