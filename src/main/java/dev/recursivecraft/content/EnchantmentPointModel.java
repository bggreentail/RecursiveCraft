package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.List;

/** Binary point arithmetic used by the enchantment exchanger. */
public final class EnchantmentPointModel {
    private EnchantmentPointModel() { }

    public static long pointsForLevel(int level) {
        if (level <= 0) return 0;
        return level >= 64 ? Long.MAX_VALUE : 1L << (level - 1);
    }

    /** Highest-first greedy binary decomposition, e.g. 13 -> [4, 3, 1]. */
    public static List<Integer> split(long points, int maxLevel) {
        List<Integer> result = new ArrayList<>();
        long remaining = Math.max(0, points);
        for (int level = Math.min(63, Math.max(1, maxLevel)); level >= 1; level--) {
            long value = pointsForLevel(level);
            while (remaining >= value) {
                result.add(level);
                remaining -= value;
            }
        }
        return List.copyOf(result);
    }

    public static long saturatedAdd(long left, long right) {
        if (right <= 0) return Math.max(0, left);
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    public static long saturatedMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }
}
