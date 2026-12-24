package dev.recursivecraft.content;

/** Registry identities and levels; independent of stack count and foreign card names. */
public final class TieredUpgradePolicy {
    public enum Kind { SPEED("speed_card"), FORTUNE("fortune_card");
        public final String path;
        Kind(String path) { this.path=path; }
        public String id(int level) {
            if(level<1||level>4)throw new IllegalArgumentException("Card level: "+level);
            return "recursivecraft:"+path+(level==1?"":"_"+level);
        }
        public int level(String id) { for(int i=1;i<=4;i++)if(id(i).equals(id))return i;return 0; }
    }
    private TieredUpgradePolicy() { }
    public static int multiplier(int level) { return 1<<Math.clamp(level,0,4); }
}
