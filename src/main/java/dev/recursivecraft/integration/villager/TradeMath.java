package dev.recursivecraft.integration.villager;

/** Small trade calculations kept free of game runtime dependencies for testing. */
final class TradeMath {
    private TradeMath() {}

    static int averageStackSize(long totalOutput, long occurrences, int maxOutput) {
        if (totalOutput <= 0 || occurrences <= 0) return 1;
        long rounded = Math.round(totalOutput / (double) occurrences);
        return (int) Math.max(1, Math.min(Math.max(1, maxOutput), rounded));
    }
}
