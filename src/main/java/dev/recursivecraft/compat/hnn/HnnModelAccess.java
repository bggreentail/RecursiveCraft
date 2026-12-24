package dev.recursivecraft.compat.hnn;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Reflective dispatch works when the same binary type is a class in 6.3 and an interface in 6.5. */
final class HnnModelAccess {
    private record Key(String name, Class<?> parameter) {}
    private static final ClassValue<Map<Key,Method>> METHODS = new ClassValue<>() {
        @Override protected Map<Key,Method> computeValue(Class<?> type) { return new ConcurrentHashMap<>(); }
    };
    private final Class<?> contract;
    HnnModelAccess(Class<?> contract) { this.contract=contract; }
    Object read(Object model, String name) { return invoke(model,new Key(name,null)); }
    int requiredData(Object model, Class<?> tierType, Object tier) {
        return ((Number)invoke(model,new Key("getRequiredData",tierType),tier)).intValue();
    }
    private Object invoke(Object model,Key key,Object... args) {
        try {
            var method=METHODS.get(contract).computeIfAbsent(key,ignored -> {
                try { return key.parameter()==null ? contract.getMethod(key.name())
                        : contract.getMethod(key.name(),key.parameter()); }
                catch(NoSuchMethodException failure) {throw new IllegalStateException("Unsupported HNN model API: "+key.name(),failure);}
            });
            return method.invoke(model,args);
        } catch(ReflectiveOperationException failure) {throw new IllegalStateException("Unable to read HNN model "+key.name(),failure);}
    }
}
