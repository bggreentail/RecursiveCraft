package dev.recursivecraft.content;

/** Direction and overlap policy, shared by runtime and offline tests. */
public final class MossBusPolicy {
    private MossBusPolicy() {}
    public static boolean input(boolean enabled, boolean valid, boolean empty, boolean matched,
                                boolean inverted, boolean outputEnabled, boolean outputMatched) {
        return enabled && valid && (empty || matched != inverted) && !(outputEnabled && outputMatched);
    }
    public static boolean output(boolean enabled, boolean valid, boolean empty, boolean matched) {
        return enabled && valid && !empty && matched;
    }
    public static int operations(int speedCards) {
        return switch (Math.clamp(speedCards, 0, 4)) { case 1 -> 8; case 2 -> 32; case 3 -> 64; case 4 -> 96; default -> 1; };
    }
    /** A tier replaces that many AE cards; mixed cards never add or multiply their levels. */
    public static int speedLevel(int aeCards, int tier) { return Math.clamp(Math.max(aeCards, tier), 0, 4); }
    public static int operations(int aeCards, int tier) { return operations(speedLevel(aeCards, tier)); }
    public static int capacity(int cards) { return Math.min(63, 18 + Math.max(0, cards) * 9); }
}
