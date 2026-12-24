package dev.recursivecraft.client;

/** Pixel bounds shared by enchantment labels and their trailing point totals. */
public record EnchantmentRowLayout(int textX,int nameWidth,int pointsX,int pointsWidth) {
    public static EnchantmentRowLayout fit(int width,int nameWidth,int pointsWidth,boolean remove) {
        int textX=23,available=Math.max(0,width-textX-3-(remove?24:0));
        int gap=pointsWidth>0?4:0;
        int amount=Math.min(Math.max(0,pointsWidth),Math.max(0,available-8-gap));
        int title=Math.min(Math.max(0,nameWidth),Math.max(0,available-amount-gap));
        return new EnchantmentRowLayout(textX,title,textX+title+gap,amount);
    }
}
