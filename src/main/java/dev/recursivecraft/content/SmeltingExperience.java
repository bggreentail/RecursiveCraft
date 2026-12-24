package dev.recursivecraft.content;

/** Vanilla AbstractFurnaceBlockEntity's batch XP rounding, with an injected random sample. */
public final class SmeltingExperience {
    private SmeltingExperience() {}
    public static int points(int completed,float recipeExperience,double random) {
        float total=completed*recipeExperience;
        if(completed<=0 || !Float.isFinite(total) || total<=0)return 0;
        int floor=(int)Math.min(Integer.MAX_VALUE,Math.floor(total));
        return floor<Integer.MAX_VALUE && random<total-floor ? floor+1 : floor;
    }
}
