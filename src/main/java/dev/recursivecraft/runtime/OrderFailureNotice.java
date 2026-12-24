package dev.recursivecraft.runtime;

/** Bounded observed exception context carried by the existing order message field. */
public final class OrderFailureNotice {
    private static final String PREFIX="order.recursivecraft.internal_error|";
    public record Detail(int step,String type,String cause) {}
    private OrderFailureNotice() {}
    public static String encode(Throwable failure,int step) {
        Throwable cause=failure;
        var seen=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable,Boolean>());
        for(int n=0;n<8 && cause.getCause()!=null && seen.add(cause.getCause());n++)cause=cause.getCause();
        return PREFIX+Math.max(-1,Math.min(65535,step))+"|"+clean(cause.getClass().getSimpleName(),64)+"|"+clean(cause.getMessage(),180);
    }
    private static String clean(String value,int maximum) {
        if(value==null)return "";
        value=value.replace('|',' ').replace('\n',' ').replace('\r',' ').replace('\t',' ');
        return value.substring(0,Math.min(value.length(),maximum));
    }
    public static Detail decode(String message) {
        if(message==null || !message.startsWith(PREFIX) || message.length()>512)return null;
        var fields=message.substring(PREFIX.length()).split("\\|",-1);
        if(fields.length!=3 || !fields[1].matches("[A-Za-z0-9_$]{1,64}"))return null;
        try {
            int step=Integer.parseInt(fields[0]);
            return step>=-1 && step<=65535?new Detail(step,fields[1],fields[2]):null;
        } catch(NumberFormatException invalid) {return null;}
    }
}
