package dev.recursivecraft.runtime;

import dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade;
import java.util.List;

/** One item per slot. Shared by JEI, planning and server withdrawal through UpgradePlanning. */
public final class TerminalUpgradeRecipes {
    private TerminalUpgradeRecipes() { }

    /** Optional alternatives may be absent; an absent whole slot rejects the whole recipe. */
    public static <T> List<List<T>> resolve(Upgrade upgrade, java.util.function.Function<String, T> lookup) {
        var result = new java.util.ArrayList<List<T>>();
        for (var alternatives : slots(upgrade)) {
            var choices = alternatives.stream().map(lookup).filter(java.util.Objects::nonNull).toList();
            if (choices.isEmpty()) return List.of();
            result.add(choices);
        }
        return List.copyOf(result);
    }

    public static List<List<String>> slots(Upgrade upgrade) {
        return switch (upgrade) {
            case REPLENISHMENT -> recipe("minecraft:chest", "minecraft:hopper", "ae2:formation_core", "ae2:calculation_processor");
            case FLUID -> recipe("minecraft:bucket", "minecraft:cauldron",
                    "ae2:fluix_crystal", "ae2:logic_processor");
            case EXPERIENCE -> recipe("minecraft:amethyst_shard", "minecraft:experience_bottle",
                    "minecraft:enchanting_table", "ae2:calculation_processor");
            case SMELTING -> recipe("minecraft:furnace", "minecraft:blast_furnace",
                    "minecraft:smoker");
            case MAGNET -> recipe("minecraft:iron_block", "minecraft:compass", "minecraft:ender_pearl",
                    "ae2:annihilation_core", "ae2:logic_processor");
            case FEEDING -> recipe("minecraft:golden_apple", "minecraft:hopper",
                    "ae2:formation_core", "ae2:logic_processor");
            case LIGHTING -> recipe("minecraft:lantern", "minecraft:daylight_detector",
                    "minecraft:glowstone_dust", "ae2:logic_processor");
            case DETECTOR -> recipe("ae2:level_emitter", "ae2:view_cell", "ae2:calculation_processor",
                    "ae2:logic_processor", "minecraft:comparator", "ae2:quartz_glass");
            case TOOLS -> recipe("minecraft:leather", "minecraft:leather", "minecraft:leather",
                    "minecraft:leather", "minecraft:chest", "ae2:basic_card",
                    "ae2:logic_processor");
            case PROJECTION -> recipe("recursivecraft:projection_helper", "minecraft:ender_pearl",
                    "minecraft:diamond", "ae2:engineering_processor");
            case POWER -> recipe("recursivecraft:power_input", "minecraft:redstone_block",
                    "ae2:energy_cell", "ae2:engineering_processor");
            // Area acceleration and autonomous mining are late-game capabilities.
            // Repeatable boss loot replaces a consumed unique dragon egg.
            case ACCELERATION -> recipe("minecraft:clock", "minecraft:nether_star", "minecraft:echo_shard",
                    "minecraft:ender_pearl", "minecraft:redstone_block", "ae2:engineering_processor");
            case MINING -> recipe("minecraft:netherite_pickaxe", "minecraft:nether_star",
                    "minecraft:dragon_breath", "minecraft:ender_chest",
                    "ae2:annihilation_core", "ae2:engineering_processor");
            case CHISEL -> List.of(List.of("chisel:chisel", "rechiseled:chisel"),
                    List.of("minecraft:stonecutter"), List.of("ae2:calculation_processor"));
            case ANVIL, SMITHING, STONECUTTING -> List.of();
        };
    }

    private static List<List<String>> recipe(String... items) {
        if (items.length < 1 || items.length > 9) throw new IllegalArgumentException("Upgrade recipe needs 1-9 slots");
        return java.util.Arrays.stream(items).map(List::of).toList();
    }
}
