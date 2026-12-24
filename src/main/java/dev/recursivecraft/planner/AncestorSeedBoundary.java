package dev.recursivecraft.planner;

import java.util.List;
import java.util.Map;

/** Detects when a dependency branch introduces a missing seed from its own parent path. */
public final class AncestorSeedBoundary {
    private AncestorSeedBoundary() {
    }

    public static <K> boolean introduced(
            Map<K, Long> before, Map<K, Long> after, List<K> ancestors) {
        for (K resource : ancestors) {
            if (after.getOrDefault(resource, 0L) > before.getOrDefault(resource, 0L)) return true;
        }
        return false;
    }
}
