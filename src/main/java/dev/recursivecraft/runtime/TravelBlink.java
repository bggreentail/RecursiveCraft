package dev.recursivecraft.runtime;

import java.util.OptionalDouble;
import java.util.function.DoublePredicate;

/** Near walls may be crossed; distant obstacles stop the blink before the obstacle. */
public final class TravelBlink {
    private TravelBlink() { }
    public static OptionalDouble distance(double range, double obstacle, DoublePredicate safe) {
        if (!Double.isFinite(range) || range < 2 || Double.isNaN(obstacle) || obstacle < 0) return OptionalDouble.empty();
        if (obstacle < 3) {
            for (double d = Math.max(2, obstacle + .25); d <= range; d += .25)
                if (safe.test(d)) return OptionalDouble.of(d);
        } else {
            for (double d = Math.min(range, obstacle - .35); d >= 2; d -= .25)
                if (safe.test(d)) return OptionalDouble.of(d);
        }
        return OptionalDouble.empty();
    }
}
