package dev.recursivecraft.minecraft;

import appeng.recipes.handlers.InscriberProcessType;
import appeng.recipes.handlers.InscriberRecipe;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.fml.ModList;

/** Reads item, fluid and Mekanism chemical recipes into one planner graph. */
public final class UnifiedRecipeIndex {
    private static final Map<RecipeManager, RecipeCache> RECIPE_CACHES = new WeakHashMap<>();
    private static final Map<RecipeHolder<?>, List<RecipeSpec<CraftResource>>> HOLDER_CACHE =
            new WeakHashMap<>();
    private static final Set<String> REPORTED_UNSAFE_RECIPE_TYPES = ConcurrentHashMap.newKeySet();

    private UnifiedRecipeIndex() {
    }

    public static synchronized List<RecipeSpec<CraftResource>> readRecipes(
            RecipeManager manager, HolderLookup.Provider registries, Set<String> availableFamilies) {
        Collection<RecipeHolder<?>> ordered = manager.getOrderedRecipes();
        RecipeCache cache = RECIPE_CACHES.get(manager);
        if (cache == null || cache.source != ordered) {
            cache = new RecipeCache(ordered);
            RECIPE_CACHES.put(manager, cache);
        }
        RecipeCache activeCache = cache;

        Set<String> missingFamilies = new java.util.HashSet<>(availableFamilies);
        missingFamilies.removeAll(activeCache.byFamily.keySet());
        if (!missingFamilies.isEmpty()) {
            Map<String, List<RecipeSpec<CraftResource>>> discovered = new HashMap<>();
            missingFamilies.forEach(family -> discovered.put(family, new ArrayList<>()));
            for (RecipeHolder<?> holder : ordered) {
                String family = RecipeFamilies.of(holder.value());
                List<RecipeSpec<CraftResource>> target = discovered.get(family);
                if (target != null) target.addAll(specsFor(holder, registries));
            }
            discovered.forEach((family, recipes) ->
                    activeCache.byFamily.put(family, List.copyOf(recipes)));
            activeCache.selections.clear();
        }

        Set<String> key = Set.copyOf(availableFamilies);
        return activeCache.selections.computeIfAbsent(key, ignored -> {
            List<RecipeSpec<CraftResource>> result = new ArrayList<>();
            for (String family : key) {
                result.addAll(activeCache.byFamily.getOrDefault(family, List.of()));
            }
            return List.copyOf(result);
        });
    }

    public static synchronized List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        return HOLDER_CACHE.computeIfAbsent(holder, ignored -> parseSpecs(holder, registries));
    }

    /** Publish only a completely validated family, in the original holder order. */
    public static synchronized void warmFamily(RecipeManager manager,Object source,String family,
            List<RecipeSpec<CraftResource>> recipes) {
        if(manager.getOrderedRecipes()!=source)return;
        RecipeCache cache=RECIPE_CACHES.get(manager);
        if(cache==null || cache.source!=source) {
            cache=new RecipeCache(manager.getOrderedRecipes());RECIPE_CACHES.put(manager,cache);
        }
        cache.byFamily.put(family,List.copyOf(recipes));
        cache.selections.clear();
    }

    /** Called on the server thread only, after content and tag validation. */
    public static synchronized void restore(RecipeHolder<?> holder,List<RecipeSpec<CraftResource>> specs) {
        DynamicCraftingRecipeSupport.rememberInheritedInputs(holder, specs);
        if(ModList.get().isLoaded("productivebees")&&ProductiveBeeRecipes.supports(holder)) specs=ProductiveBeeRecipes.specs(holder);
        if(ModList.get().isLoaded("immersiveengineering")&&ImmersiveEngineeringRecipeSupport.supports(holder))
            specs=ImmersiveEngineeringRecipeSupport.executableVariants(holder,specs);
        if(ModList.get().isLoaded("touhou_little_maid")&&TouhouAltarRecipes.supports(holder)) specs=TouhouAltarRecipes.specs(holder);
        HOLDER_CACHE.put(holder,List.copyOf(specs));
    }

    // Read back the adapted value, without repeating discovery or reentering
    // specsFor. Keep restore() as the canonical dynamic adapter entry point.
    public static synchronized List<RecipeSpec<CraftResource>> restoreValidated(
            RecipeHolder<?> holder,List<RecipeSpec<CraftResource>> specs) {
        restore(holder,specs);
        return HOLDER_CACHE.get(holder);
    }

    public static synchronized void invalidate(RecipeManager manager) {
        RECIPE_CACHES.remove(manager);
        HOLDER_CACHE.clear();
    }

    private static List<RecipeSpec<CraftResource>> parseSpecs(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (DynamicCraftingRecipeSupport.supports(holder))
            return DynamicCraftingRecipeSupport.specsFor(holder, registries);
        var adapted = RecipeCompatibilityBindings.DECODERS.dispatch(
                new RecipeCompatibilityBindings.Context(holder, registries));
        if (adapted != null) return adapted;
        try {
            RecipeSpec<CraftResource> item = itemSpec(holder, registries);
            if (item == null) return List.of();
            RecipeSpec<CraftResource> fluidContainers = fluidContainerSpec(holder, item);
            return fluidContainers == null ? List.of(item) : List.of(item, fluidContainers);
        } catch (RuntimeException | LinkageError exception) {
            String recipeType = holder.value().getClass().getName();
            if (REPORTED_UNSAFE_RECIPE_TYPES.add(recipeType)) {
                RecursiveCraftMod.LOGGER.warn(
                        "Skipping unsafe third-party recipe {} of type {} during recursive recipe indexing",
                        holder.id(), recipeType, exception);
            }
            return List.of();
        }
    }

    private static final class RecipeCache {
        private final Collection<RecipeHolder<?>> source;
        private final Map<String, List<RecipeSpec<CraftResource>>> byFamily = new HashMap<>();
        private final Map<Set<String>, List<RecipeSpec<CraftResource>>> selections = new HashMap<>();

        private RecipeCache(Collection<RecipeHolder<?>> source) {
            this.source = source;
        }
    }

    public static RecipeSpec<CraftResource> specFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries, CraftResource output) {
        return specsFor(holder, registries).stream()
                .filter(spec -> spec.output().equals(output)).findFirst().orElse(null);
    }

    public static RecipeSpec<CraftResource> specFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries,
            CraftResource output, ResourceLocation requestedId) {
        return specsFor(holder, registries).stream()
                .filter(spec -> spec.output().equals(output))
                .filter(spec -> requestedId == null || spec.id().equals(requestedId.toString())
                        || (SophisticatedStorageRecipeSupport.supports(holder) || DynamicCraftingRecipeSupport.supports(holder))
                                && requestedId.equals(holder.id()))
                .findFirst().orElse(null);
    }

    public static boolean isFluidContainerRecipe(ResourceLocation id) {
        return id != null && id.getNamespace().equals("recursivecraft")
                && id.getPath().startsWith("fluid_container/");
    }

    public static ResourceLocation originalRecipeId(ResourceLocation id) {
        if(id!=null&&id.getPath().contains("/recursivecraft_output_")) {
            return ResourceLocation.fromNamespaceAndPath(id.getNamespace(),id.getPath().substring(0,id.getPath().lastIndexOf("/recursivecraft_output_")));
        }
        if (!isFluidContainerRecipe(id)) return id;
        String value = id.getPath().substring("fluid_container/".length());
        int slash = value.indexOf('/');
        return slash <= 0 || slash == value.length() - 1 ? id
                : ResourceLocation.tryBuild(value.substring(0, slash), value.substring(slash + 1));
    }

    private static RecipeSpec<CraftResource> fluidContainerSpec(
            RecipeHolder<?> holder, RecipeSpec<CraftResource> original) {
        List<RecipeSpec.IngredientSpec<CraftResource>> replaced = new ArrayList<>();
        boolean changed = false;
        int sourceIndex = 0;
        for (Ingredient ingredient : holder.value().getIngredients()) {
            if (ingredient.isEmpty()) continue;
            if (sourceIndex >= original.ingredients().size()) return null;
            List<CraftResource> fluids = Arrays.stream(ingredient.getItems())
                    .map(ItemStack::getItem)
                    .map(UnifiedRecipeIndex::fluidForBucket)
                    .filter(value -> value != null)
                    .distinct().toList();
            if (fluids.isEmpty()) {
                replaced.add(original.ingredients().get(sourceIndex));
            } else {
                replaced.add(new RecipeSpec.IngredientSpec<>(fluids, 1_000));
                changed = true;
            }
            sourceIndex++;
        }
        if (!changed) return null;
        ResourceLocation originalId = holder.id();
        ResourceLocation virtualId = ResourceLocation.fromNamespaceAndPath("recursivecraft",
                "fluid_container/" + originalId.getNamespace() + "/" + originalId.getPath());
        return new RecipeSpec<>(virtualId.toString(), original.output(), original.outputCount(), replaced);
    }

    private static CraftResource fluidForBucket(Item bucket) {
        if (bucket == null) return null;
        for (var fluid : BuiltInRegistries.FLUID) {
            if (fluid.getBucket() == bucket) return CraftResource.fluid(fluid);
        }
        return null;
    }

    private static RecipeSpec<CraftResource> itemSpec(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        // A trim recipe's getResultItem is a display sample, not a fixed output.
        if (holder.value() instanceof net.minecraft.world.item.crafting.SmithingTrimRecipe) return null;
        ItemStack output = holder.value().getResultItem(registries);
        List<Ingredient> sourceIngredients = holder.value() instanceof net.minecraft.world.item.crafting.SmithingRecipe smithing
                ? SmithingIngredients.read(smithing, registries) : holder.value().getIngredients();
        if (output.isEmpty() || sourceIngredients.isEmpty() || holder.value().isIncomplete()) return null;
        List<RecipeSpec.IngredientSpec<CraftResource>> ingredients = new ArrayList<>();
        Map<Integer, Map<CraftResource, Long>> reuseCapacities = craftingReuseCapacities(holder);
        for (int slot = 0; slot < sourceIngredients.size(); slot++) {
            Ingredient ingredient = sourceIngredients.get(slot);
            if (ingredient.isEmpty()) continue;
            List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                    .filter(stack -> !stack.isEmpty())
                    .map(CraftResource::item)
                    .distinct().toList();
            if (alternatives.isEmpty()) return null;
            ingredients.add(new RecipeSpec.IngredientSpec<>(
                    alternatives, 1, 1, reuseCapacities.getOrDefault(slot, Map.of())));
        }
        return ingredients.isEmpty() ? null : new RecipeSpec<>(
                holder.id().toString(), CraftResource.item(output), output.getCount(), ingredients);
    }

    static RecipeSpec<CraftResource> inscriberSpec(RecipeHolder<?> holder) {
        if (!(holder.value() instanceof InscriberRecipe recipe)) return null;
        ItemStack output = recipe.getResultItem();
        if (output.isEmpty()) return null;
        List<RecipeSpec.IngredientSpec<CraftResource>> ingredients = new ArrayList<>();
        long plateReuse = recipe.getProcessType() == InscriberProcessType.INSCRIBE
                ? Long.MAX_VALUE : 1;
        addItemIngredient(ingredients, recipe.getTopOptional(), plateReuse);
        addItemIngredient(ingredients, recipe.getMiddleInput(), 1);
        addItemIngredient(ingredients, recipe.getBottomOptional(), plateReuse);
        return ingredients.isEmpty() ? null : new RecipeSpec<>(holder.id().toString(),
                CraftResource.item(output), output.getCount(), ingredients);
    }

    private static void addItemIngredient(
            List<RecipeSpec.IngredientSpec<CraftResource>> result,
            Ingredient ingredient,
            long reuseCapacity) {
        if (ingredient.isEmpty()) return;
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item)
                .distinct().toList();
        if (!alternatives.isEmpty()) {
            result.add(new RecipeSpec.IngredientSpec<>(alternatives, 1, reuseCapacity));
        }
    }

    private static Map<Integer, Map<CraftResource, Long>> craftingReuseCapacities(RecipeHolder<?> holder) {
        if (!(holder.value() instanceof CraftingRecipe recipe)) return Map.of();
        List<Ingredient> ingredients = recipe.getIngredients();
        List<ItemStack> chosen = new ArrayList<>();
        for (Ingredient ingredient : ingredients) {
            ItemStack[] choices = ingredient.getItems();
            chosen.add(ingredient.isEmpty() || choices.length == 0 ? ItemStack.EMPTY : choices[0].copyWithCount(1));
        }
        int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : Math.max(1, Math.min(3, chosen.size()));
        int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : Math.max(1, (chosen.size()+width-1)/width);
        Map<Integer, Map<CraftResource, Long>> result = new HashMap<>();
        // Reusable alternatives can have completely different lifetimes. Never
        // apply the first tag member's wear to the whole tag (e.g. infusion crystals).
        for (int slot=0; slot<ingredients.size(); slot++) {
            Ingredient ingredient=ingredients.get(slot);
            Map<CraftResource, Long> capacities=new HashMap<>();
            for (ItemStack alternative:ingredient.getItems()) {
                if(alternative.isEmpty())continue;
                ItemStack before=alternative.copyWithCount(1);
                try {
                    if(recipe.getClass()==ShapedRecipe.class || recipe.getClass()==net.minecraft.world.item.crafting.ShapelessRecipe.class) {
                        long capacity=reusableCapacity(ingredient,before,before.copy().getCraftingRemainingItem());
                        if(capacity>1)capacities.put(CraftResource.item(before),capacity);
                        continue;
                    }
                    List<ItemStack> probe=chosen.stream().map(ItemStack::copy).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
                    probe.set(slot,before.copy());
                    NonNullList<ItemStack> remainders=recipe.getRemainingItems(craftingInput(width,height,probe));
                    if(slot<remainders.size()) {
                        long capacity=reusableCapacity(ingredient,before,remainders.get(slot));
                        if(capacity>1)capacities.put(CraftResource.item(before),capacity);
                    }
                } catch(RuntimeException ignored) { /* Unknown returns remain consumed inputs. */ }
            }
            if(!capacities.isEmpty())result.put(slot,Map.copyOf(capacities));
        }
        return Map.copyOf(result);
    }

    private static CraftingInput craftingInput(int width, int height, List<ItemStack> chosen) {
        List<ItemStack> slots = new ArrayList<>(chosen);
        while (slots.size() < width * height) slots.add(ItemStack.EMPTY);
        return CraftingInput.of(width, height, slots);
    }

    private static long reusableCapacity(Ingredient ingredient, ItemStack before, ItemStack after) {
        if (before.isEmpty() || after.isEmpty() || !ingredient.test(after)) return 1;
        if (ItemStack.isSameItem(before, after) && before.isDamageableItem() && after.isDamageableItem()) {
            int wear = after.getDamageValue() - before.getDamageValue();
            if (wear > 0) {
                long durability = Math.max(1, before.getMaxDamage() - before.getDamageValue());
                return Math.max(1, (durability + wear - 1L) / wear);
            }
        }
        // The recipe returns an item that still satisfies the same ingredient and
        // does not consume durability: one catalyst can serve every operation.
        return Long.MAX_VALUE;
    }

}
