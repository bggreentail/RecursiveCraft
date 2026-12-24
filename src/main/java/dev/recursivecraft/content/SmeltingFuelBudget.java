package dev.recursivecraft.content;

/** Fuel is measured in recipe progress, shared across all parallel lanes. */
public final class SmeltingFuelBudget {
    public static final int FE_PER_PROGRESS=20;
    private SmeltingFuelBudget() { }
    public static double work(double speed,int stored,int cookingTime,double progress) {
        return Math.max(0,Math.min(speed,(double)Math.max(1,cookingTime)*Math.min(64,Math.max(0,stored))-progress));
    }
    public static int energy(double progress) {
        return (int)Math.min(Integer.MAX_VALUE,Math.ceil(Math.max(0,progress)*FE_PER_PROGRESS));
    }
}
