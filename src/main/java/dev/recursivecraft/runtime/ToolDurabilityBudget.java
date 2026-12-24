package dev.recursivecraft.runtime;

/** Leave the configured reserve after the full next action, with no arithmetic overflow. */
public final class ToolDurabilityBudget {
    private ToolDurabilityBudget() { }
    public static boolean safe(int maximum,int damage,int cost,int percent) {
        long reserve=Math.max(1,(long)Math.max(0,maximum)*Math.clamp(percent,0,99)/100);
        return (long)maximum-Math.max(0,damage)-Math.max(1,cost)>=reserve;
    }
}
