package dev.recursivecraft.client.integration.jei;

import java.util.*;
import java.util.function.*;

/** Validate every identity before touching JEI visibility; restore originals if replacement fails. */
final class RecipeEditorDisplayCache {
    private final Map<String, Object> versions = new LinkedHashMap<>();
    @SuppressWarnings("unchecked")
    <T> List<T> replace(List<T> seed, List<T> previous, List<T> values, Function<T, String> fingerprint,
                       Consumer<List<T>> add, Consumer<List<T>> hide, Consumer<List<T>> unhide) {
        var staged = new LinkedHashMap<>(versions);
        if (staged.isEmpty()) for (T value : seed) staged.put(fingerprint.apply(value), value);
        var canonical = new ArrayList<T>(); var additions = new ArrayList<T>();
        for (T value : values) {
            String key = fingerprint.apply(value);
            T existing = (T) staged.get(key);
            if (existing == null) { existing = value; staged.put(key, value); additions.add(value); }
            canonical.add(existing);
        }
        var next = List.copyOf(canonical);
        try {
            if (!additions.isEmpty()) add.accept(List.copyOf(additions));
            versions.clear(); versions.putAll(staged);
            hide.accept(previous);
            unhide.accept(next);
            return next;
        } catch (RuntimeException failure) {
            try { hide.accept(next); }
            catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            try { unhide.accept(previous); }
            catch (RuntimeException rollback) { failure.addSuppressed(rollback); }
            throw failure;
        }
    }
}
