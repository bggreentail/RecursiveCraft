package dev.recursivecraft.runtime;

public final class AccelerationCostPolicy {
    private AccelerationCostPolicy(){}
    public static int next(int current,int configuredMax){
        int maximum=Math.max(2,Integer.highestOneBit(Math.max(2,configuredMax)));
        return (int)Math.min(maximum,Math.max(2,2L*current));
    }
    /** JDT charges multiplier * configured mB for 600 ticks. Round fractional mB up. */
    public static long fluidCost(int factor,int ticks,double mbPerRate){
        double cost=factor*Math.max(0,mbPerRate)*ticks/600d;
        return cost>=Long.MAX_VALUE?Long.MAX_VALUE:Math.max(0,(long)Math.ceil(cost));
    }
    /** Only a finite, bank-prepaid boost has unused time to refund. */
    public static long unusedTimeRefund(int factor,long expiresNanos,long nowNanos,
            long prepaidMillis,boolean continuous,boolean fluidPaid) {
        if(continuous||fluidPaid||factor<=1||prepaidMillis<=0||expiresNanos<=nowNanos)return 0;
        long remainingNanos=expiresNanos-nowNanos;
        // Bound the refund by the original prepaid duration, never an expiry sentinel.
        long remainingMillis=Math.min(prepaidMillis,remainingNanos<0?Long.MAX_VALUE:remainingNanos/1_000_000L);
        long ticks=remainingMillis/50;
        long costPerTick=50L*(factor-1L);
        return ticks>Long.MAX_VALUE/costPerTick?Long.MAX_VALUE:ticks*costPerTick;
    }
}
