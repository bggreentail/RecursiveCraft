package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeContentHash;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.*;

/** Finite native special-crafting variants. Never interpret an empty display result as a recipe.
 * Both indexing and execution use native matches/assemble; mod potion and flower registries
 * are read from the current registry/tag generation, not a hardcoded vanilla recipe list. */
public final class DynamicCraftingRecipeSupport {
    private static final java.util.Set<String> REPORTED_FAILURES = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Set<ResourceLocation> INHERITED_INPUTS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private DynamicCraftingRecipeSupport() {}

    public static boolean supports(RecipeHolder<?> holder) {
        return holder != null && supports(holder.value());
    }

    /** Component-carrying inputs cannot be replaced by an arbitrary named/filled stack:
     * its inherited output would no longer be the product promised by the finite catalog.
     * Remember IDs conservatively across reloads; no inventory or registry objects are retained. */
    public static boolean inheritsComponents(ResourceLocation item) {
        return INHERITED_INPUTS.contains(item);
    }

    public static void rememberInheritedInputs(RecipeHolder<?> holder, List<RecipeSpec<CraftResource>> specs) {
        if (holder.value().getClass() != ArmorDyeRecipe.class && holder.value().getClass() != ShulkerBoxColoring.class) return;
        for (var spec : specs) if (!spec.ingredients().isEmpty())
            for (var input : spec.ingredients().getFirst().alternatives()) INHERITED_INPUTS.add(input.id());
    }

    private static boolean supports(Object recipe) {
        // Subclasses can change dependencies/outputs. They need their own adapter, not guessed grids.
        return recipe != null && (recipe.getClass() == TippedArrowRecipe.class
                || recipe.getClass() == SuspiciousStewRecipe.class
                || recipe.getClass() == FireworkRocketRecipe.class
                || recipe.getClass() == ArmorDyeRecipe.class
                || recipe.getClass() == ShulkerBoxColoring.class);
    }

    public static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (!supports(holder)) return List.of();
        var recipe = (CraftingRecipe) holder.value();
        var results = new LinkedHashMap<String, RecipeSpec<CraftResource>>();
        if (recipe instanceof TippedArrowRecipe) {
            addArrow(results, holder.id(), recipe, registries, new ItemStack(Items.LINGERING_POTION));
            registries.lookupOrThrow(Registries.POTION).listElements().forEach(potion -> {
                var lingering = PotionContents.createItemStack(Items.LINGERING_POTION, potion);
                addArrow(results, holder.id(), recipe, registries, lingering);
            });
        } else if (recipe instanceof SuspiciousStewRecipe) {
            for (var flower : BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.SMALL_FLOWERS)) {
                add(results, holder.id(), recipe, registries, List.of(new ItemStack(Items.BROWN_MUSHROOM),
                        new ItemStack(Items.RED_MUSHROOM), new ItemStack(Items.BOWL), new ItemStack(flower)));
            }
        } else if (recipe instanceof FireworkRocketRecipe) {
            for (int duration = 1; duration <= 3; duration++) {
                var slots = new ArrayList<ItemStack>(); slots.add(new ItemStack(Items.PAPER));
                for (int i = 0; i < duration; i++) slots.add(new ItemStack(Items.GUNPOWDER));
                add(results, holder.id(), recipe, registries, slots);
            }
        } else if (recipe instanceof ArmorDyeRecipe) {
            var dyes = BuiltInRegistries.ITEM.stream().filter(item -> item instanceof DyeItem).toList();
            for (var item : BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.DYEABLE)) for (var dye : dyes)
                add(results, holder.id(), recipe, registries, List.of(new ItemStack(item), new ItemStack(dye)));
        } else if (recipe instanceof ShulkerBoxColoring) {
            var dyes = BuiltInRegistries.ITEM.getTagOrEmpty(net.neoforged.neoforge.common.Tags.Items.DYES);
            var boxes = BuiltInRegistries.ITEM.stream().filter(item -> item instanceof net.minecraft.world.item.BlockItem block
                    && block.getBlock() instanceof net.minecraft.world.level.block.ShulkerBoxBlock).toList();
            for (var box : boxes) for (var dye : dyes)
                add(results, holder.id(), recipe, registries, List.of(new ItemStack(box), new ItemStack(dye)));
        }
        var specs = List.copyOf(results.values());
        rememberInheritedInputs(holder, specs);
        return specs;
    }

    private static void addArrow(LinkedHashMap<String, RecipeSpec<CraftResource>> results, ResourceLocation id,
            CraftingRecipe recipe, HolderLookup.Provider registries, ItemStack lingering) {
        var slots = new ArrayList<ItemStack>();
        for (int i = 0; i < 9; i++) slots.add(i == 4 ? lingering : new ItemStack(Items.ARROW));
        add(results, id, recipe, registries, slots);
    }

    private static void add(LinkedHashMap<String, RecipeSpec<CraftResource>> results, ResourceLocation id,
            CraftingRecipe recipe, HolderLookup.Provider registries, List<ItemStack> slots) {
        try {
            addVerified(results, id, recipe, registries, slots);
        } catch (RuntimeException | LinkageError failure) {
            if (REPORTED_FAILURES.add(id + ":" + failure.getClass().getName()))
                dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Skipping invalid dynamic crafting variant for {}", id, failure);
        }
    }

    private static void addVerified(LinkedHashMap<String, RecipeSpec<CraftResource>> results, ResourceLocation id,
            CraftingRecipe recipe, HolderLookup.Provider registries, List<ItemStack> slots) {
        CraftingInput input = input(recipe, slots);
        if (input == null || !recipe.matches(input, null)) return;
        ItemStack output = recipe.assemble(input, registries);
        if (output.isEmpty()) return;
        CraftResource product = CraftResource.item(output);
        var ingredients = slots.stream().map(stack -> new RecipeSpec.IngredientSpec<>(
                List.of(CraftResource.item(stack)), 1)).toList();
        // Different flowers may have the same effect: keep their independent valid routes.
        String fingerprint = product.wire() + "\n" + ingredients.stream()
                .map(value -> value.alternatives().getFirst().wire()).collect(java.util.stream.Collectors.joining("\n"));
        String variantId = id + "/recursivecraft_output_dynamic_" + RecipeContentHash.hash(fingerprint).substring(0, 32);
        var byproducts = new LinkedHashMap<CraftResource, Long>();
        for (var remainder : recipe.getRemainingItems(input)) if (!remainder.isEmpty())
            byproducts.merge(CraftResource.item(remainder), (long) remainder.getCount(), Long::sum);
        var returned = byproducts.entrySet().stream().map(entry ->
                new RecipeSpec.OutputSpec<>(entry.getKey(), entry.getValue(), 1_000_000)).toList();
        results.put(variantId, new RecipeSpec<>(variantId, product, output.getCount(), ingredients, returned));
    }

    /** Native special recipes expose no ingredients. Rebuild their verified grid from the
     * server-resolved spec's selected ingredients; ordinary recipe paths are untouched. */
    public static List<Ingredient> ingredients(CraftingRecipe recipe, List<CraftResource> selected,
            HolderLookup.Provider registries) {
        if (!supports(recipe)) return null;
        var slots = new ArrayList<ItemStack>();
        for (var resource : selected) {
            if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return List.of();
            var stack = resource.itemStack(registries);
            if (stack.isEmpty()) return List.of();
            slots.add(stack.copyWithCount(1));
        }
        CraftingInput input = input(recipe, slots);
        if (input == null || !recipe.matches(input, null) || recipe.assemble(input, registries).isEmpty()) return List.of();
        return slots.stream().map(Ingredient::of).toList();
    }

    private static CraftingInput input(CraftingRecipe recipe, List<ItemStack> slots) {
        int count = slots.size();
        boolean valid = recipe instanceof TippedArrowRecipe ? count == 9
                : recipe instanceof SuspiciousStewRecipe ? count == 4
                : recipe instanceof ArmorDyeRecipe || recipe instanceof ShulkerBoxColoring ? count == 2
                : recipe instanceof FireworkRocketRecipe && count >= 2 && count <= 4;
        if (!valid) return null;
        // No permutations: the potion stays at index four in the original 3x3 grid.
        int width = count == 9 ? 3 : count == 4 ? 2 : Math.min(3, count);
        int height = (count + width - 1) / width;
        var padded = new ArrayList<>(slots);
        while (padded.size() < width * height) padded.add(ItemStack.EMPTY);
        return CraftingInput.of(width, height, padded);
    }
}
