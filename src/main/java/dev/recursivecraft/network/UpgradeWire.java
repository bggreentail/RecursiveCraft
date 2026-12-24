package dev.recursivecraft.network;

/** Resource identity is never truncated; all upgrade request/reply strings share this bound. */
public final class UpgradeWire {
    public static final int MAX_LENGTH = 32767;
    public static final int MAX_STATE_BYTES = 32 * 1024 * 1024;
    private UpgradeWire() { }
    public static boolean accepts(String wire) { return wire != null && wire.length() <= MAX_LENGTH; }
}
