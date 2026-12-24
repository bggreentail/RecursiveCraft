package dev.recursivecraft.integration.ae2;

import appeng.api.stacks.AEKey;

/** Optional Applied Flux FE key, without loading its classes when it is absent. */
public final class AeFeFuelBridge {
    private static final String KEY="com.glodblock.github.appflux.common.me.key.FluxKey";
    private static final String TYPE="com.glodblock.github.appflux.common.me.key.type.EnergyType";
    private static boolean resolved;
    private static AEKey fe;
    private AeFeFuelBridge() { }
    public static boolean isFE(AEKey key) {
        return key!=null && key.getClass().getName().equals(KEY)
                && key.getPrimaryKey() instanceof Enum<?> type && type.name().equals("FE");
    }
    public static synchronized AEKey key() {
        if(resolved)return fe;
        resolved=true;
        try {
            Class<?> type=Class.forName(TYPE);
            fe=(AEKey)Class.forName(KEY).getMethod("of",type).invoke(null,type.getField("FE").get(null));
            return fe;
        } catch(ReflectiveOperationException | LinkageError ignored) { return null; }
    }
}
