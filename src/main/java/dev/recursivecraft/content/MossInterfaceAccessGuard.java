package dev.recursivecraft.content;

import java.util.*;

/** Source-grid identity guards synchronous extraction AND inventory enumeration. */
public final class MossInterfaceAccessGuard implements AutoCloseable {
    private static final ThreadLocal<Set<Object>> PATH=ThreadLocal.withInitial(()->Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Object grid;
    private final boolean entered;
    private MossInterfaceAccessGuard(Object grid){this.grid=grid;entered=grid!=null&&PATH.get().add(grid);}
    public static MossInterfaceAccessGuard enter(Object grid){return new MossInterfaceAccessGuard(grid);}
    public boolean entered(){return entered;}
    public static boolean contains(Object grid){return PATH.get().contains(grid);}
    @Override public void close(){if(entered){var path=PATH.get();path.remove(grid);if(path.isEmpty())PATH.remove();}}
}
