package dev.recursivecraft.content;

/** Slot identity and simulation-only multipliers shared by the menu and settlement. */
public final class SpawnerCardPolicy {
    public enum Kind {
        SIMULATION("recursivecraft:entity_simulation_card", 1, "模拟"),
        FORTUNE("recursivecraft:fortune_card", 1, "增收"),
        SPEED("recursivecraft:speed_card", 1, "加速"),
        TRAVERSAL("recursivecraft:traversal_card", 1, "遍历"),
        FABRICATION("recursivecraft:spawn_egg_fabrication_card", 1, "造蛋");
        public final String itemId, label;
        public final int limit;
        Kind(String itemId, int limit, String label) { this.itemId=itemId; this.limit=limit; this.label=label; }
        public boolean accepts(String id) { return this==FORTUNE?TieredUpgradePolicy.Kind.FORTUNE.level(id)>0:this==SPEED?TieredUpgradePolicy.Kind.SPEED.level(id)>0:itemId.equals(id); }
    }
    private SpawnerCardPolicy() { }
    public static int multiplier(boolean simulation, int count) {
        return simulation ? 1 << Math.clamp(count, 0, 4) : 1;
    }
}
