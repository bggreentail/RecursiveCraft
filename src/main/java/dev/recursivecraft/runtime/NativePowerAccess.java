package dev.recursivecraft.runtime;

import static dev.recursivecraft.runtime.GeneratorOutputAdapters.*;

/** Fixed, reviewed native accessors for optional mixins. Never searches for suggestive names. */
public final class NativePowerAccess {
    private NativePowerAccess(){}
    public static Object invoke(Object target,String method){return call(target,method);}
    public static Object member(Object target,String name){return field(target,name);}
    public static double wide(Object value){return ((Number)call(value,"doubleValue")).doubleValue();}
    static long wideLong(Object value){
        long unsigned=number(call(value,"getIntegerPart"));
        return unsigned<0?Long.MAX_VALUE:unsigned;
    }
    /** Only around one explicit production/removal operation, never around a tick.
     * Needed for void APIs and WideAmount APIs that return the buffer instead of accepted energy.
     */
    public static double before(Object container,String getter) {
        if(!PowerGridMeter.watching(container))return Double.NaN;
        Object value=call(container,getter);
        return value instanceof Number n?n.doubleValue():wide(value);
    }
    public static void after(Object container,String getter,double before,int channel) {
        if(!Double.isFinite(before))return;
        double after=before(container,getter);
        PowerGridMeter.record(container,channel,channel==2?before-after:after-before);
    }
}
