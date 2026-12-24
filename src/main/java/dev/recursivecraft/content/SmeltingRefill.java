package dev.recursivecraft.content;

import java.util.function.IntUnaryOperator;

/** Top up each assigned lane without deleting its existing physical input. */
public final class SmeltingRefill {
    private SmeltingRefill() {}
    public static int fill(int current,int stackLimit,boolean enabled,IntUnaryOperator extract) {
        int wanted=Math.max(0,Math.min(64,stackLimit)-current);
        if(!enabled || wanted==0)return current;
        return current+extract.applyAsInt(wanted);
    }
}
