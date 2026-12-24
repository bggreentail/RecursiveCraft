package dev.recursivecraft.integration.spawner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Removing a modifier replays the suffix instead of discarding unrelated later edits. */
public final class SpawnerModifierHistory {
    private SpawnerModifierHistory() { }
    public static <T> List<T> remove(List<T> entries, int index, Function<T, int[]> before,
                                    Function<T, int[]> after, BiFunction<int[], T, T> replay) {
        var result = new ArrayList<>(entries.subList(0, index));
        int[] profile = before.apply(entries.get(index)).clone();
        for (int i = index + 1; i < entries.size(); i++) {
            T rebuilt = replay.apply(profile, entries.get(i));
            if (rebuilt == null) return null;
            result.add(rebuilt);
            profile = after.apply(rebuilt).clone();
        }
        return result;
    }
}
