package dev.recursivecraft.content;

/** Bounded client-only visual samples; never stores or moves world blocks. */
public final class SingularityAnimation {
    public static final int CAPACITY = 8, LIFETIME = 32;
    private final int[] states = new int[CAPACITY], ages = new int[CAPACITY];
    private int cursor;
    public SingularityAnimation() { java.util.Arrays.fill(ages, LIFETIME); }
    public void capture(int state) {
        states[cursor] = state;
        ages[cursor] = 0;
        cursor = (cursor + 1) % CAPACITY;
    }
    public void tick() { for (int i=0;i<CAPACITY;i++) ages[i] = Math.min(LIFETIME, ages[i]+1); }
    public int state(int i) { return states[i]; }
    public boolean visible(int i) { return ages[i] < LIFETIME; }
    public float progress(int i,float partial) { return Math.clamp((ages[i]+partial)/LIFETIME,0,1); }
    public static float radius(float progress) { return 1.24F*(1-Math.clamp(progress,0,1)); }
    public static float scale(float progress) { float t=1-Math.clamp(progress,0,1); return .38F*t*t; }
}
