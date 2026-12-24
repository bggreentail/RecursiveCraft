package dev.recursivecraft.runtime;

/** Pure policy shared by selection and regression tests; units are vanilla food points. */
public final class FeedingPolicy {
    private FeedingPolicy() { }

    public static boolean shouldFeed(int strategy, int food, float saturation, boolean hurt, boolean regeneration) {
        return strategy == 0 ? hurt && regeneration && (food < 20 || saturation < 6) : food < 20;
    }

    public static double score(int strategy, int food, float saturation, int nutrition, float addedSaturation) {
        int hungerGain = Math.min(20 - food, nutrition);
        float saturationGain = Math.min(Math.max(0, food + hungerGain - saturation), addedSaturation);
        if (nutrition <= 0 && saturationGain <= 0) return Double.NEGATIVE_INFINITY;
        if (strategy == 1 && nutrition > 20 - food) return Double.NEGATIVE_INFINITY;
        if (hungerGain <= 0 && saturationGain <= 0) return Double.NEGATIVE_INFINITY;
        double useful = hungerGain + saturationGain;
        double waste = Math.max(0, nutrition - hungerGain) + Math.max(0, addedSaturation - saturationGain);
        // Efficient waits for a fitting meal, then maximizes recovered food per item.
        // Smart balances both bars and penalizes overflow; hungry deliberately favors small bites.
        return strategy == 2 ? 100 - nutrition + saturationGain * 0.01 : useful - waste * (strategy == 3 ? 2 : 1);
    }

    public static String normalize(String value) {
        return value.startsWith("item|") ? value : "item|" + value;
    }

    public static boolean matches(String marker, String candidate) {
        String a = normalize(marker), b = normalize(candidate);
        return a.equals(b) || a.indexOf('|', 5) < 0 && b.startsWith(a + "|");
    }
}
