package dev.recursivecraft.runtime;

import net.minecraft.resources.ResourceLocation;

/** Physical machines with exact-inventory recipe matching must never receive stacked operations. */
final class MachineBatchPolicy {
    private MachineBatchPolicy() { }
    static boolean dissolution(ResourceLocation block) {
        return block != null && block.toString().equals("industrialforegoing:dissolution_chamber");
    }
    static boolean stackableGrowthSlots(ResourceLocation block) {
        return block != null && block.getNamespace().equals("ae2cs")
                && block.getPath().equals("crystal_growth_chamber");
    }
    static boolean singleRecipe(ResourceLocation block) {
        return block != null && block.getNamespace().equals("powah")
                && block.getPath().equals("energizing_orb");
    }
    static boolean capacitySized(ResourceLocation block) {
        return stackableGrowthSlots(block) || block != null
                && (block.getNamespace().equals("enderio") || block.getNamespace().equals("enderio_evolution")
                || block.getNamespace().equals("useless_mod"));
    }
    static long limit(ResourceLocation block, long requested) {
        return singleRecipe(block) || dissolution(block) ? Math.min(1, requested) : requested;
    }
}
