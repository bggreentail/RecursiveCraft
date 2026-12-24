package dev.recursivecraft.content;

/** Menu order viewed from the model's control panel (-Z): left is +X, far is +Z. */
public final class FarmBedLayout {
    private FarmBedLayout() {}
    public static float x(int slot) { return (1.5F-(slot % 4))*.489F; }
    public static float z(int slot) { return (1.5F-(slot / 4))*.408F-.129F; }
    public static float progress(int ticks,int duration) { return Math.clamp(ticks/(float)duration,0,1); }
    public static int stageIndex(int ticks,int duration,int stages) {
        return Math.round((stages-1)*progress(ticks,duration));
    }
}
