package dev.recursivecraft.runtime;

import java.util.List;

public final class TravelUpgradeRecipePolicy {
    private TravelUpgradeRecipePolicy() { }
    public static List<String> materials(boolean enderIo) {
        // Compatibility changes the travel action, not the cost of unlocking it.
        return List.of("recursivecraft:moss_crystal", "minecraft:ender_pearl", "minecraft:compass", "minecraft:redstone");
    }
}
