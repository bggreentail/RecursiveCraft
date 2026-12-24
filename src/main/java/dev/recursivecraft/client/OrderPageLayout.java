package dev.recursivecraft.client;

/** Shared execution-page geometry. The top stays anchored when the content height changes. */
final class OrderPageLayout {
    static final int ROW_HEIGHT = 39;
    static int queueWidth(int width) { return Math.clamp(width / 5, 120, 136); }
    static int height(int available, int orders, boolean working) {
        int content = working ? 350 : Math.clamp(124 + Math.min(6, orders) * ROW_HEIGHT, 220, 350);
        return Math.min(available, content);
    }
    static int accelerationWidth(int width) { return queueWidth(width) - 16; }
    static int trackWidth(int width) { return accelerationWidth(width) - 32 - 6 - 30; }
    static int controlsX(int width) { return Math.max(queueWidth(width)+16,width-196); }
    static int tabWidth(int width) { return (width-16-controlsX(width)-4)/2; }
}
