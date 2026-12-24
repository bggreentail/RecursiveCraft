package dev.recursivecraft.schematic;

import java.util.function.Supplier;

/** Suppresses only the synchronous wire onPlace callback of a projection write. */
public final class ProjectionWirePlacement {
    private static final ThreadLocal<Boolean> WRITING = new ThreadLocal<>();

    private ProjectionWirePlacement() {}

    public static boolean defersInitialization() { return Boolean.TRUE.equals(WRITING.get()); }

    static <T> T write(Supplier<T> action) {
        Boolean previous = WRITING.get();
        WRITING.set(true);
        try { return action.get(); }
        finally {
            if (previous == null) WRITING.remove();
            else WRITING.set(previous);
        }
    }
}
