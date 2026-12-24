package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Independent propagation drops are gated; crops that are also their own produce stay productive. */
public final class FarmSeedOutputPolicy {
    private FarmSeedOutputPolicy() { }
    public static final TagKey<Item> INDEPENDENT_SEEDS = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("recursivecraft:independent_farm_seeds"));
    public static final TagKey<Item> MAIN_PRODUCE = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("recursivecraft:farm_main_produce"));
    private static final TagKey<Item> SAPLINGS = TagKey.create(Registries.ITEM,
            ResourceLocation.parse("minecraft:saplings"));
    public static boolean independent(ItemStack drop, ItemStack source, boolean directProduce,
            boolean tree, boolean distinctProduce) {
        if (drop.is(MAIN_PRODUCE)) return false;
        if (drop.is(INDEPENDENT_SEEDS)) return true;
        if (drop.is(Items.WHEAT_SEEDS) || drop.is(Items.BEETROOT_SEEDS)
                || drop.is(Items.PUMPKIN_SEEDS) || drop.is(Items.MELON_SEEDS)) return true;
        if (tree && (drop.is(SAPLINGS) || drop.is(source.getItem()))) return true;
        // A distinct harvest product proves that an exact copy of the template is propagation material.
        // Direct-output flowers, cane and crystal recipes explicitly keep their main result.
        return !directProduce && distinctProduce && ItemStack.isSameItemSameComponents(drop, source)
                && !source.is(Items.CARROT) && !source.is(Items.POTATO)
                && !source.is(Items.NETHER_WART) && !source.is(Items.SWEET_BERRIES)
                && !source.is(Items.GLOW_BERRIES);
    }
    public static List<ItemStack> filter(List<ItemStack> drops, ItemStack source,
            boolean enabled, boolean directProduce, boolean tree) {
        boolean distinct = drops.stream().anyMatch(stack -> !stack.isEmpty() && !stack.is(source.getItem()));
        List<ItemStack> result = new ArrayList<>();
        for (ItemStack stack : drops) if (!stack.isEmpty()
                && (enabled || !independent(stack, source, directProduce, tree, distinct))) result.add(stack.copy());
        return result;
    }
}
