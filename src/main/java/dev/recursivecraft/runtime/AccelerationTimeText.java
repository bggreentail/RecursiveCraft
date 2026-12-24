package dev.recursivecraft.runtime;

/** Shared balance label for the activation message and world overlay. */
public final class AccelerationTimeText {
    private AccelerationTimeText() {}
    /** -1 describes per-tick acceleration that follows an order/region. */
    public static long remainingMillis(boolean continuous,long expiresNanos,long nowNanos) {
        return continuous?-1:Math.max(0,(expiresNanos-nowNanos)/1_000_000L);
    }
    public static int remainingSeconds(long millis) {
        if(millis<0)return -1;
        return (int)Math.min(Integer.MAX_VALUE,millis/1000+(millis%1000==0?0:1));
    }
    public static String remaining(int seconds) {
        return seconds<0?"持续加速":"剩余 "+seconds+" 秒";
    }
    public static String balance(long milliseconds,boolean unlimited) {
        if(unlimited)return "无限";
        long seconds=Math.max(0,milliseconds)/1000;
        if(seconds>=3600)return seconds/3600+" 时 "+seconds/60%60+" 分 "+seconds%60+" 秒";
        if(seconds>=60)return seconds/60+" 分 "+seconds%60+" 秒";
        return seconds+" 秒";
    }
}
