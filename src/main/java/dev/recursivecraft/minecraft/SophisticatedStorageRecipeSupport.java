package dev.recursivecraft.minecraft;

import dev.recursivecraft.planner.RecipeContentHash;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.state.properties.WoodType;

/** Native single-storage tier upgrades inherit components from their storage input. */
public final class SophisticatedStorageRecipeSupport {
    private static final String PACKAGE = "net.p3pp3rf1y.sophisticatedstorage.";
    private static final Set<String> TYPES = Set.of(PACKAGE + "crafting.StorageTierUpgradeRecipe",
            PACKAGE + "crafting.StorageTierUpgradeShapelessRecipe");
    private SophisticatedStorageRecipeSupport() {}

    public static boolean supports(RecipeHolder<?> holder) {
        return holder != null && TYPES.contains(holder.value().getClass().getName());
    }

    @SuppressWarnings("unchecked")
    public static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (!supports(holder) || !(holder.value() instanceof CraftingRecipe recipe)) return List.of();
        var type = (DataComponentType<WoodType>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(
                ResourceLocation.parse("sophisticatedstorage:wood_type"));
        if (type == null) return List.of();
        var woods = new ArrayList<Optional<WoodType>>(); woods.add(Optional.empty());
        WoodType.values().sorted(Comparator.comparing(WoodType::name)).forEach(wood -> woods.add(Optional.of(wood)));
        return variants(holder.id(), recipe, registries, woods, SophisticatedStorageRecipeSupport::woodStorage,
                (stack, wood) -> { wood.ifPresent(value -> stack.set(type, value)); return stack; });
    }

    private static boolean woodStorage(ItemStack stack) {
        for (Class<?> itemType = stack.getItem().getClass(); itemType != null; itemType = itemType.getSuperclass())
            if (itemType.getName().equals(PACKAGE + "item.WoodStorageBlockItem")) return true;
        return false;
    }

    /** All specialization is checked through the native ingredient, matches and assemble methods.
     * Other slots retain their alternatives; the admitted native wrappers only derive components from one storage slot. */
    static <V> List<RecipeSpec<CraftResource>> variants(ResourceLocation id, CraftingRecipe recipe,
            HolderLookup.Provider registries, List<V> variants, Predicate<ItemStack> inherited,
            BiFunction<ItemStack, V, ItemStack> specialize) {
        List<Ingredient> source = recipe.getIngredients();
        if (source.isEmpty() || source.size() > 9 || recipe.isIncomplete()) return List.of();
        int storageSlot = -1;
        var original = new ArrayList<List<ItemStack>>();
        for (int slot = 0; slot < source.size(); slot++) {
            Ingredient ingredient = source.get(slot);
            List<ItemStack> choices = ingredient.isEmpty() ? List.of() : Arrays.stream(ingredient.getItems())
                    .filter(stack -> !stack.isEmpty()).map(stack -> stack.copyWithCount(1)).toList();
            if (!ingredient.isEmpty() && choices.isEmpty()) return List.of();
            if (choices.stream().anyMatch(inherited)) {
                if (storageSlot >= 0 || !choices.stream().allMatch(inherited)) return List.of();
                storageSlot = slot;
            }
            original.add(choices);
        }
        if (storageSlot < 0) return List.of();
        var results = new LinkedHashMap<CraftResource, RecipeSpec<CraftResource>>();
        CraftResource displayOutput = CraftResource.item(recipe.getResultItem(registries));
        for (V variant : variants) for (ItemStack storage : original.get(storageSlot)) {
            ItemStack exact = specialize.apply(storage.copy(), variant);
            if (exact == null || exact.isEmpty() || !source.get(storageSlot).test(exact)) continue;
            var slots = new ArrayList<ItemStack>();
            for (int slot = 0; slot < source.size(); slot++) slots.add(slot == storageSlot ? exact
                    : original.get(slot).isEmpty() ? ItemStack.EMPTY : original.get(slot).getFirst().copy());
            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : Math.min(3, slots.size());
            int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : (slots.size() + width - 1) / width;
            while (slots.size() < width * height) slots.add(ItemStack.EMPTY);
            CraftingInput input = CraftingInput.of(width, height, slots);
            if (!recipe.matches(input, null)) continue;
            ItemStack assembled = recipe.assemble(input, registries);
            if (assembled.isEmpty()) continue;
            CraftResource output = CraftResource.item(assembled);
            var inputs = new ArrayList<RecipeSpec.IngredientSpec<CraftResource>>(); int flatStorage = -1;
            for (int slot = 0; slot < source.size(); slot++) {
                if (source.get(slot).isEmpty()) continue;
                if (slot == storageSlot) { flatStorage = inputs.size(); inputs.add(new RecipeSpec.IngredientSpec<>(List.of(CraftResource.item(exact)), 1)); }
                else inputs.add(new RecipeSpec.IngredientSpec<>(original.get(slot).stream().map(CraftResource::item).distinct().toList(), 1));
            }
            results.put(output, definition(id, displayOutput, output, output.wire(), assembled.getCount(), inputs,
                    flatStorage, results.get(output)));
        }
        return List.copyOf(results.values());
    }

    /** Merge only native-proven inputs with identical exact output, never different component variants. */
    static <K> RecipeSpec<K> definition(ResourceLocation id, K displayOutput, K output, String wire, long count,
            List<RecipeSpec.IngredientSpec<K>> source, int inheritedSlot, RecipeSpec<K> previous) {
        var inputs = new ArrayList<>(source);
        if (previous != null) {
            if (!previous.output().equals(output) || previous.outputCount() != count || previous.ingredients().size() != inputs.size())
                throw new IllegalArgumentException("Inconsistent native inherited recipe");
            for (int slot = 0; slot < inputs.size(); slot++) if (slot != inheritedSlot && !previous.ingredients().get(slot).equals(inputs.get(slot)))
                throw new IllegalArgumentException("Inconsistent native non-storage input");
            var alternatives = new LinkedHashSet<>(previous.ingredients().get(inheritedSlot).alternatives());
            alternatives.addAll(inputs.get(inheritedSlot).alternatives());
            inputs.set(inheritedSlot, new RecipeSpec.IngredientSpec<>(List.copyOf(alternatives), inputs.get(inheritedSlot).amount()));
        }
        String specId = output.equals(displayOutput) ? id.toString()
                : id + "/recursivecraft_output_wood_" + RecipeContentHash.hash(wire).substring(0, 32);
        return new RecipeSpec<>(specId, output, count, inputs);
    }

    /** The JEI holder is a display copy; only its ID is used and the server resolves its own holder. */
    public static ResourceLocation displayRecipeId(Object display) {
        if (display == null || !display.getClass().getName().equals(PACKAGE + "compat.recipeviewers.common.TierUpgradeDisplayRecipe")) return null;
        return recipeHolderId(display);
    }
    static ResourceLocation recipeHolderId(Object display) {
        try {
            Object holder = display.getClass().getMethod("recipeHolder").invoke(display);
            return holder instanceof RecipeHolder<?> recipe ? recipe.id() : null;
        } catch (ReflectiveOperationException | RuntimeException failure) { return null; }
    }
}
